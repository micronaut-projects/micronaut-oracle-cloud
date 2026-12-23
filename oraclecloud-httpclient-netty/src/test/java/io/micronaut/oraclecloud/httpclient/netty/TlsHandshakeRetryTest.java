package io.micronaut.oraclecloud.httpclient.netty;

import com.oracle.bmc.http.client.HttpClient;
import com.oracle.bmc.http.client.HttpProvider;
import com.oracle.bmc.http.client.Method;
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

import javax.net.ssl.SSLHandshakeException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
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

            AtomicInteger retries = new AtomicInteger();
            BmcException e = Assertions.assertThrows(BmcException.class, () -> call(client, retries));

            Assertions.assertInstanceOf(SslHandshakeTimeoutException.class, rootCause(e));
            Assertions.assertTrue(e.isClientSide());
            Assertions.assertEquals(1, retries.get());
            Assertions.assertEquals(2, server.connections.size());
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
            Exception e = Assertions.assertThrows(Exception.class, () -> call(client, retries));

            Throwable cause = e;
            while (cause != null && !(cause instanceof SSLHandshakeException)) {
                cause = cause.getCause();
            }
            Assertions.assertNotNull(cause, () -> "Not a handshake failure: " + e);
            Assertions.assertEquals(0, retries.get());
        }
    }

    private static void call(HttpClient client, AtomicInteger retries) {
        ClientCall.builder(client, new ManagedBlockingTest.FakeRequest(), ManagedBlockingTest.FakeResponse.Builder::new)
            .logger(LOG, "tlsHandshakeRetry")
            .method(Method.GET)
            .appendPathPart("/")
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
        private final ServerSocket serverSocket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());

        SilentServer() throws IOException {
            Thread acceptor = new Thread(() -> {
                try {
                    while (true) {
                        connections.add(serverSocket.accept());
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
