package io.micronaut.oraclecloud.httpclient.netty;

import com.oracle.bmc.circuitbreaker.CircuitBreakerConfiguration;
import com.oracle.bmc.circuitbreaker.OciCircuitBreaker;
import com.oracle.bmc.http.client.HttpClient;
import com.oracle.bmc.http.client.HttpProvider;
import com.oracle.bmc.http.client.HttpRequest;
import com.oracle.bmc.http.client.HttpResponse;
import com.oracle.bmc.http.client.Method;
import com.oracle.bmc.http.internal.CircuitBreakerHelper;
import com.oracle.bmc.http.internal.ClientCall;
import com.oracle.bmc.model.BmcException;
import com.oracle.bmc.retrier.RetryConfiguration;
import com.oracle.bmc.waiter.MaxAttemptsTerminationStrategy;
import io.micronaut.context.ApplicationContext;
import io.micronaut.http.client.exceptions.HttpClientException;
import io.micronaut.http.client.exceptions.UnprocessedRequestException;
import io.micronaut.runtime.server.EmbeddedServer;
import io.netty.handler.ssl.SslHandshakeTimeoutException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.SSLException;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.channels.ClosedChannelException;
import java.security.cert.CertificateException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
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
        try (BrokenTlsServer server = new BrokenTlsServer(false);
             ApplicationContext context = ApplicationContext.run(Map.of(
                 "oci.client.ssl.handshake-timeout", "300ms",
                 "oci.netty.legacy-netty-client", legacy
             ));
             HttpClient client = context.getBean(HttpProvider.class).newBuilder().baseUri(server.uri()).build()) {

            OciCircuitBreaker circuitBreaker = CircuitBreakerHelper.makeCircuitBreaker(client, CircuitBreakerConfiguration.builder()
                .minimumNumberOfCalls(2)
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
    void closedHandshakeIsRetried() throws Exception {
        checkClosedHandshakeIsRetried(false);
    }

    @Test
    void legacyClosedHandshakeIsRetried() throws Exception {
        checkClosedHandshakeIsRetried(true);
    }

    private void checkClosedHandshakeIsRetried(boolean legacy) throws Exception {
        try (BrokenTlsServer server = new BrokenTlsServer(true)) {
            checkConnectFailureIsRetried(legacy, server.uri(), ClosedChannelException.class);
            Assertions.assertEquals(2, server.connections.size());
        }
    }

    @Test
    void unknownHostIsRetried() throws Exception {
        checkConnectFailureIsRetried(false, URI.create("https://unknown-host.invalid"), UnknownHostException.class);
    }

    @Test
    void legacyUnknownHostIsRetried() throws Exception {
        checkConnectFailureIsRetried(true, URI.create("https://unknown-host.invalid"), UnknownHostException.class);
    }

    private void checkConnectFailureIsRetried(boolean legacy, URI uri, Class<? extends Throwable> expectedCause) throws Exception {
        try (ApplicationContext context = ApplicationContext.run(Map.of("oci.netty.legacy-netty-client", legacy));
             HttpClient client = context.getBean(HttpProvider.class).newBuilder().baseUri(uri).build()) {

            OciCircuitBreaker circuitBreaker = CircuitBreakerHelper.makeCircuitBreaker(client, CircuitBreakerConfiguration.builder()
                .minimumNumberOfCalls(2)
                .build());
            AtomicInteger retries = new AtomicInteger();
            BmcException e = Assertions.assertThrows(BmcException.class, () -> call(client, circuitBreaker, retries));

            Assertions.assertInstanceOf(expectedCause, rootCause(e));
            Assertions.assertEquals(1, retries.get());
            Assertions.assertFalse(circuitBreaker.tryAcquirePermission(), "Both failures should count and open the circuit breaker");
        }
    }

    @Test
    void resetWhileWritingHandshakeIsRetried() throws Exception {
        try (ApplicationContext context = ApplicationContext.run();
             HttpClient client = context.getBean(HttpProvider.class).newBuilder().baseUri(URI.create("https://localhost")).build()) {
            // a real reset is reported like this or as a ClosedChannelException, depending on the timing
            SSLException reset = new SSLException("failure when writing TLS control frames", new IOException("Connection reset by peer"));
            Assertions.assertTrue(client.isProcessingException(new UnprocessedRequestException(UnprocessedRequestException.Reason.CONNECT, "Connect Error: test", reset)));
            Assertions.assertFalse(client.isProcessingException(new UnprocessedRequestException(UnprocessedRequestException.Reason.CONNECT, "Connect Error: test", new SSLException("Received fatal alert: handshake_failure"))));
            Assertions.assertFalse(client.isProcessingException(new UnprocessedRequestException(UnprocessedRequestException.Reason.CONNECT, "Connect Error: test", new SSLException("Invalid status response", new IOException("Malformed response")))));
        }
    }

    @Test
    void unsentRequestIsRetried() throws Exception {
        try (ApplicationContext context = ApplicationContext.run();
             HttpClient client = context.getBean(HttpProvider.class).newBuilder().baseUri(URI.create("https://localhost")).build()) {
            Assertions.assertTrue(client.isProcessingException(new UnprocessedRequestException(UnprocessedRequestException.Reason.CLOSED_BEFORE_WRITE, "test", new ClosedChannelException())));
            Assertions.assertTrue(client.isProcessingException(new UnprocessedRequestException(UnprocessedRequestException.Reason.STREAM_REFUSED, "test", null)));
            Assertions.assertFalse(client.isProcessingException(new UnprocessedRequestException(UnprocessedRequestException.Reason.POOL_ACQUIRE, "test", null)));
        }
    }

    @Test
    void responseFailureIsNotRetried() throws Exception {
        OciNettyClientFilter<Object> filter = new OciNettyClientFilter<>() {
            @Override
            public Object beforeRequest(HttpRequest request) {
                return request;
            }

            @Override
            public HttpResponse afterResponse(HttpRequest request, HttpResponse response, Throwable throwable, Object context) {
                // this is how the Micronaut client wraps failures after the request has been sent
                throw new HttpClientException("Error occurred reading HTTP response: null", new ClosedChannelException());
            }
        };
        try (ApplicationContext context = ApplicationContext.run();
             EmbeddedServer server = context.getBean(EmbeddedServer.class).start();
             HttpClient client = new NettyHttpProvider().newBuilder()
                 .baseUri(server.getURI())
                 .property(NettyClientProperties.OCI_NETTY_CLIENT_FILTERS_KEY, List.of(filter))
                 .build()) {

            AtomicInteger retries = new AtomicInteger();
            Exception e = Assertions.assertThrows(Exception.class, () -> call(client, null, retries));

            Assertions.assertInstanceOf(ClosedChannelException.class, rootCause(e));
            Assertions.assertEquals(0, retries.get());
        }
    }

    @Test
    void closedRequestBodyIsNotRetried() throws Exception {
        checkClosedRequestBodyIsNotRetried(false);
    }

    @Test
    void legacyClosedRequestBodyIsNotRetried() throws Exception {
        checkClosedRequestBodyIsNotRetried(true);
    }

    private void checkClosedRequestBodyIsNotRetried(boolean legacy) throws Exception {
        try (ApplicationContext context = ApplicationContext.run(Map.of("oci.netty.legacy-netty-client", legacy));
             EmbeddedServer server = context.getBean(EmbeddedServer.class).start();
             HttpClient client = context.getBean(HttpProvider.class).newBuilder().baseUri(server.getURI()).build()) {

            InputStream closedFile = new InputStream() {
                @Override
                public int read() throws IOException {
                    throw new ClosedChannelException();
                }
            };
            Throwable failure = Assertions.assertThrows(ExecutionException.class, () -> client.createRequest(Method.POST)
                .appendPathPart("/")
                .body(closedFile, 10L)
                .execute()
                .toCompletableFuture()
                .get(10, TimeUnit.SECONDS));

            Assertions.assertInstanceOf(ClosedChannelException.class, rootCause(failure));
            for (Throwable t = failure; t != null; t = t.getCause()) {
                Assertions.assertFalse(client.isProcessingException((Exception) t), t::toString);
            }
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
     * Server that accepts TCP connections but never answers the TLS client hello. It either stays silent or closes the
     * connection.
     */
    private static final class BrokenTlsServer implements AutoCloseable {
        final List<Socket> connections = new CopyOnWriteArrayList<>();
        final CountDownLatch twoConnections = new CountDownLatch(2);
        private final ServerSocket serverSocket = new ServerSocket(0, 50, InetAddress.getByName("localhost"));

        BrokenTlsServer(boolean closeAfterClientHello) throws IOException {
            Thread acceptor = new Thread(() -> {
                try {
                    while (true) {
                        Socket connection = serverSocket.accept();
                        connections.add(connection);
                        if (closeAfterClientHello) {
                            connection.getInputStream().read(new byte[8192]);
                            connection.close();
                        }
                        twoConnections.countDown();
                    }
                } catch (IOException ignored) {
                    // server closed
                }
            }, "broken-tls-server");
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
