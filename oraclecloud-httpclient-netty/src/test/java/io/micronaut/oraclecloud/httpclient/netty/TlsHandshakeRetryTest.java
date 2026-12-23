package io.micronaut.oraclecloud.httpclient.netty;

import com.oracle.bmc.circuitbreaker.CircuitBreakerConfiguration;
import com.oracle.bmc.circuitbreaker.OciCircuitBreaker;
import com.oracle.bmc.http.client.HttpClient;
import com.oracle.bmc.http.client.HttpProvider;
import com.oracle.bmc.http.client.Method;
import com.oracle.bmc.http.internal.CircuitBreakerHelper;
import com.oracle.bmc.http.internal.ClientCall;
import com.oracle.bmc.model.BmcException;
import com.oracle.bmc.retrier.RetryConfiguration;
import com.oracle.bmc.waiter.MaxAttemptsTerminationStrategy;
import io.micronaut.context.ApplicationContext;
import io.micronaut.runtime.server.EmbeddedServer;
import io.netty.handler.ssl.SslHandshakeTimeoutException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.security.cert.CertificateException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@Timeout(30)
class TlsHandshakeRetryTest {
    private static final Logger LOG = LoggerFactory.getLogger(TlsHandshakeRetryTest.class);

    @Test
    void handshakeTimeoutIsRetried() throws Exception {
        checkHandshakeTimeoutIsRetried(false);
    }

    @Test
    void legacyHandshakeTimeoutIsRetried() throws Exception {
        checkHandshakeTimeoutIsRetried(true);
    }

    private void checkHandshakeTimeoutIsRetried(boolean legacy) throws Exception {
        try (SilentServer server = new SilentServer();
             ApplicationContext context = ApplicationContext.run(Map.of(
                 "oci.client.ssl.handshake-timeout", "300ms",
                 "oci.netty.legacy-netty-client", legacy
             ));
             HttpClient client = context.getBean(HttpProvider.class).newBuilder().baseUri(server.uri()).build()) {

            OciCircuitBreaker circuitBreaker = CircuitBreakerHelper.makeCircuitBreaker(client, CircuitBreakerConfiguration.builder()
                .minimumNumberOfCalls(2)
                .slidingWindowSize(2)
                .build());
            AtomicInteger retries = new AtomicInteger();
            BmcException e = Assertions.assertThrows(BmcException.class, () -> call(client, circuitBreaker, retries));

            Assertions.assertInstanceOf(SslHandshakeTimeoutException.class, rootCause(e));
            Assertions.assertTrue(e.isTimeout());
            Assertions.assertEquals(1, retries.get());
            Assertions.assertTrue(server.twoConnections.await(10, TimeUnit.SECONDS));
            Assertions.assertEquals(2, server.connections.size());
            Assertions.assertFalse(circuitBreaker.tryAcquirePermission(), "Both timeouts should count as failures and open the circuit breaker");
        }
    }

    @Test
    void untrustedCertificateIsNotRetried() throws Exception {
        checkUntrustedCertificateIsNotRetried(false);
    }

    @Test
    void legacyUntrustedCertificateIsNotRetried() throws Exception {
        checkUntrustedCertificateIsNotRetried(true);
    }

    private void checkUntrustedCertificateIsNotRetried(boolean legacy) throws Exception {
        try (ApplicationContext context = ApplicationContext.run(Map.of(
                 "micronaut.server.ssl.enabled", true,
                 "micronaut.server.ssl.build-self-signed", true,
                 "micronaut.server.ssl.port", -1,
                 "oci.netty.legacy-netty-client", legacy
             ));
             EmbeddedServer server = context.getBean(EmbeddedServer.class).start();
             HttpClient client = context.getBean(HttpProvider.class).newBuilder().baseUri(server.getURI()).build()) {

            AtomicInteger retries = new AtomicInteger();
            Exception e = Assertions.assertThrows(Exception.class, () -> call(client, null, retries));

            Throwable cause = e;
            while (cause != null && !(cause instanceof CertificateException)) {
                cause = cause.getCause();
            }
            Assertions.assertNotNull(cause, () -> "Not a certificate failure: " + e);
            Assertions.assertEquals(0, retries.get());
        }
    }

    private static void call(HttpClient client, OciCircuitBreaker circuitBreaker, AtomicInteger retries) {
        ClientCall.builder(client, new ManagedBlockingTest.FakeRequest(), ManagedBlockingTest.FakeResponse.Builder::new)
            .logger(LOG, "tlsHandshakeRetry")
            .method(Method.GET)
            .appendPathPart("/")
            .circuitBreaker(circuitBreaker)
            .retryConfiguration(RetryConfiguration.builder()
                .terminationStrategy(new MaxAttemptsTerminationStrategy(2))
                .delayStrategy(context -> {
                    retries.incrementAndGet();
                    return 0;
                })
                .build())
            .callSync();
    }

    private static Throwable rootCause(Throwable t) {
        while (t.getCause() != null) {
            t = t.getCause();
        }
        return t;
    }

    /**
     * Server that accepts TCP connections but never answers the TLS client hello.
     */
    private static final class SilentServer implements AutoCloseable {
        final List<Socket> connections = new CopyOnWriteArrayList<>();
        final CountDownLatch twoConnections = new CountDownLatch(2);
        private final ServerSocket serverSocket = new ServerSocket(0, 50, InetAddress.getByName("localhost"));

        SilentServer() throws IOException {
            Thread acceptor = new Thread(() -> {
                try {
                    while (true) {
                        connections.add(serverSocket.accept());
                        twoConnections.countDown();
                    }
                } catch (IOException ignored) {
                    // server closed
                }
            }, "silent-server");
            acceptor.setDaemon(true);
            acceptor.start();
        }

        URI uri() {
            return URI.create("https://localhost:" + serverSocket.getLocalPort());
        }

        @Override
        public void close() throws IOException {
            serverSocket.close();
            for (Socket connection : connections) {
                connection.close();
            }
        }
    }
}
