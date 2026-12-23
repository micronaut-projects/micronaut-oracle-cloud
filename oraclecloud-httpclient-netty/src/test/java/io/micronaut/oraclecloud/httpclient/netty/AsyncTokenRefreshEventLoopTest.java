package io.micronaut.oraclecloud.httpclient.netty;

import com.oracle.bmc.auth.AbstractAuthenticationDetailsProvider;
import com.oracle.bmc.auth.RefreshableOnNotAuthenticatedProvider;
import com.oracle.bmc.http.client.HttpClient;
import com.oracle.bmc.http.client.HttpProvider;
import com.oracle.bmc.http.client.Method;
import com.oracle.bmc.http.internal.ClientCall;
import com.oracle.bmc.model.BmcException;
import com.oracle.bmc.responses.AsyncHandler;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.micronaut.context.ApplicationContext;
import io.micronaut.runtime.server.EmbeddedServer;
import io.netty.channel.EventLoopGroup;
import io.netty.util.concurrent.EventExecutor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The OCI SDK refreshes the auth token with a blocking call from the callback of a failed async request.
 */
@Timeout(60)
class AsyncTokenRefreshEventLoopTest {
    private static final Logger LOG = LoggerFactory.getLogger(AsyncTokenRefreshEventLoopTest.class);
    private static final long REFRESH_MILLIS = 2000;

    private volatile boolean refreshed;
    private volatile CountDownLatch holdUnauthorized = new CountDownLatch(0);
    private ExecutorService upstreamExecutor;
    private HttpServer upstream;

    @BeforeEach
    void startUpstream() throws IOException {
        upstreamExecutor = Executors.newCachedThreadPool();
        upstream = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        upstream.setExecutor(upstreamExecutor);
        upstream.createContext("/token", exchange -> respond(exchange, 200, "application/json", "{}"));
        upstream.createContext("/unauthorized-json", failUntilRefreshed(exchange -> {
            await(holdUnauthorized);
            respond(exchange, 401, "application/json", "{\"code\":\"NotAuthenticated\",\"message\":\"expired\"}");
        }));
        upstream.createContext("/unauthorized-text", failUntilRefreshed(exchange ->
            respond(exchange, 401, "text/plain", "expired")));
        upstream.start();
    }

    @AfterEach
    void stopUpstream() {
        upstream.stop(0);
        upstreamExecutor.shutdownNow();
    }

    @Test
    void unauthorizedJson() throws Exception {
        checkRefresh("/unauthorized-json", false);
    }

    @Test
    void unauthorizedText() throws Exception {
        checkRefresh("/unauthorized-text", false);
    }

    @Test
    void legacyUnauthorizedJson() throws Exception {
        checkRefresh("/unauthorized-json", true);
    }

    @Test
    void legacyUnauthorizedText() throws Exception {
        checkRefresh("/unauthorized-text", true);
    }

    @Test
    void refreshThroughSameClient() throws Exception {
        checkRefreshThroughSameClient(false);
    }

    @Test
    void legacyRefreshThroughSameClient() throws Exception {
        checkRefreshThroughSameClient(true);
    }

    @Test
    void concurrentRefresh() throws Exception {
        checkConcurrentRefresh(false);
    }

    @Test
    void legacyConcurrentRefresh() throws Exception {
        checkConcurrentRefresh(true);
    }

    @Test
    void failureIsReportedAfterExecutorShutdown() throws Exception {
        holdUnauthorized = new CountDownLatch(1);
        try (HttpClient client = new NettyHttpProvider().newBuilder().baseUri(upstreamUri("127.0.0.1")).build()) {
            Future<ManagedBlockingTest.FakeResponse> call = call(client, "/unauthorized-json", null);
            ((NettyHttpClient) client).blockingIoExecutor.shutdown();
            holdUnauthorized.countDown();
            ExecutionException e = assertThrows(ExecutionException.class, () -> call.get(10, TimeUnit.SECONDS));
            assertEquals(401, assertInstanceOf(BmcException.class, e.getCause()).getStatusCode());
        }
    }

    private void checkRefresh(String path, boolean legacy) throws Exception {
        try (ApplicationContext context = context(1, legacy);
             EmbeddedServer server = context.getBean(EmbeddedServer.class);
             HttpClient client = context.getBean(HttpProvider.class).newBuilder().baseUri(upstreamUri("127.0.0.1")).build()) {
            server.start();
            // the server shares the only event loop with the client
            URI health = server.getURI().resolve("/health");
            healthMillis(health);

            CountDownLatch refreshing = new CountDownLatch(1);
            RefreshingProvider provider = new RefreshingProvider(() -> {
                refreshing.countDown();
                Thread.sleep(REFRESH_MILLIS);
            });
            CompletableFuture<ManagedBlockingTest.FakeResponse> call = call(client, path, provider);
            assertTrue(refreshing.await(10, TimeUnit.SECONDS), "The token was not refreshed");
            long healthMillis = healthMillis(health);

            assertEquals(200, call.get(10, TimeUnit.SECONDS).get__httpStatusCode__());
            LOG.info("path={} legacy={} refresh={} health={}ms", path, legacy, provider.threads, healthMillis);
            assertNotOnEventLoop(context, provider);
            assertTrue(healthMillis < REFRESH_MILLIS / 2, "The event loop was blocked for " + healthMillis + "ms");
        }
    }

    private void checkRefreshThroughSameClient(boolean legacy) throws Exception {
        try (ApplicationContext context = context(1, legacy);
             HttpClient client = context.getBean(HttpProvider.class).newBuilder().baseUri(upstreamUri("127.0.0.1")).build()) {
            RefreshingProvider provider = new RefreshingProvider(() -> callSync(client));
            Future<ManagedBlockingTest.FakeResponse> call = call(client, "/unauthorized-json", provider);
            assertEquals(200, call.get(10, TimeUnit.SECONDS).get__httpStatusCode__());
            assertNotOnEventLoop(context, provider);
        }
    }

    /**
     * Like the SDK federation client, the refresh holds a lock and connects to another host. If it runs on the event
     * loops, one loop waits for the lock while the lock owner waits for a pooled connection of that loop.
     */
    private void checkConcurrentRefresh(boolean legacy) throws Exception {
        ApplicationContext context = context(2, legacy);
        HttpProvider httpProvider = context.getBean(HttpProvider.class);
        HttpClient client = httpProvider.newBuilder().baseUri(upstreamUri("127.0.0.1")).build();
        HttpClient tokenClient = httpProvider.newBuilder().baseUri(upstreamUri("localhost")).build();
        // leaves an idle connection on this loop
        CompletableFuture<Thread> tokenLoop = new CompletableFuture<>();
        call(tokenClient, "/token", null).whenComplete((r, e) -> tokenLoop.complete(Thread.currentThread()));
        Thread tokenLoopThread = tokenLoop.get(10, TimeUnit.SECONDS);

        CyclicBarrier bothFailed = new CyclicBarrier(2);
        CountDownLatch locked = new CountDownLatch(1);
        Object lock = new Object();
        RefreshingProvider provider = new RefreshingProvider(() -> {
            bothFailed.await(5, TimeUnit.SECONDS);
            if (Thread.currentThread() == tokenLoopThread) {
                locked.await();
            }
            synchronized (lock) {
                locked.countDown();
                Thread.sleep(100);
                callSync(tokenClient);
            }
        });
        // one call on each event loop
        List<CompletableFuture<ManagedBlockingTest.FakeResponse>> calls = new ArrayList<>();
        for (EventExecutor loop : context.getBean(EventLoopGroup.class)) {
            calls.add(loop.submit(() -> call(client, "/unauthorized-json", provider)).get(10, TimeUnit.SECONDS));
        }
        for (CompletableFuture<ManagedBlockingTest.FakeResponse> call : calls) {
            assertEquals(200, call.get(10, TimeUnit.SECONDS).get__httpStatusCode__());
        }
        assertNotOnEventLoop(context, provider);
        // not in a finally block: closing would hang on a blocked event loop
        client.close();
        tokenClient.close();
        context.close();
    }

    private static ApplicationContext context(int threads, boolean legacy) {
        return ApplicationContext.run(Map.of(
            "micronaut.server.port", -1,
            "micronaut.netty.event-loops.default.num-threads", threads,
            "micronaut.http.services.oci.read-timeout", "500ms",
            "endpoints.health.sensitive", false,
            "oci.netty.legacy-netty-client", legacy
        ));
    }

    private static void assertNotOnEventLoop(ApplicationContext context, RefreshingProvider provider) {
        assertFalse(provider.threads.isEmpty());
        for (EventExecutor loop : context.getBean(EventLoopGroup.class)) {
            for (Thread thread : provider.threads) {
                assertFalse(loop.inEventLoop(thread), "The token was refreshed on the event loop: " + thread);
            }
        }
    }

    private static CompletableFuture<ManagedBlockingTest.FakeResponse> call(HttpClient client, String path, AbstractAuthenticationDetailsProvider provider) {
        CompletableFuture<ManagedBlockingTest.FakeResponse> result = new CompletableFuture<>();
        ClientCall.builder(client, new ManagedBlockingTest.FakeRequest(), ManagedBlockingTest.FakeResponse.Builder::new)
            .logger(LOG, "asyncTokenRefresh")
            .method(Method.GET)
            .appendPathPart(path)
            .handleBody(Map.class, (builder, body) -> { })
            .authenticationDetailsProvider(provider)
            .callAsync(new AsyncHandler<>() {
                @Override
                public void onSuccess(ManagedBlockingTest.FakeRequest request, ManagedBlockingTest.FakeResponse response) {
                    result.complete(response);
                }

                @Override
                public void onError(ManagedBlockingTest.FakeRequest request, Throwable error) {
                    result.completeExceptionally(error);
                }
            });
        return result;
    }

    private static void callSync(HttpClient client) {
        ClientCall.builder(client, new ManagedBlockingTest.FakeRequest(), ManagedBlockingTest.FakeResponse.Builder::new)
            .logger(LOG, "refresh")
            .method(Method.GET)
            .appendPathPart("/token")
            .callSync();
    }

    private static long healthMillis(URI health) throws IOException {
        long started = System.nanoTime();
        HttpURLConnection connection = (HttpURLConnection) health.toURL().openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(10_000);
        try {
            assertEquals(200, connection.getResponseCode());
        } finally {
            connection.disconnect();
        }
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    private URI upstreamUri(String host) {
        return URI.create("http://" + host + ":" + upstream.getAddress().getPort());
    }

    private com.sun.net.httpserver.HttpHandler failUntilRefreshed(com.sun.net.httpserver.HttpHandler failure) {
        return exchange -> {
            if (refreshed) {
                respond(exchange, 200, "application/json", "{}");
            } else {
                failure.handle(exchange);
            }
        };
    }

    private static void respond(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private interface Refresh {
        void run() throws Exception;
    }

    private final class RefreshingProvider implements AbstractAuthenticationDetailsProvider, RefreshableOnNotAuthenticatedProvider<String> {
        final List<Thread> threads = new CopyOnWriteArrayList<>();
        private final Refresh refresh;

        RefreshingProvider(Refresh refresh) {
            this.refresh = refresh;
        }

        @Override
        public String refresh() {
            threads.add(Thread.currentThread());
            try {
                refresh.run();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            refreshed = true;
            return "token";
        }
    }
}
