package io.micronaut.oraclecloud.httpclient.netty;

import com.oracle.bmc.http.client.HttpClient;
import com.oracle.bmc.http.client.HttpRequest;
import com.oracle.bmc.http.client.HttpResponse;
import com.oracle.bmc.http.client.Method;
import com.oracle.bmc.http.client.StandardClientProperties;
import io.micronaut.buffer.netty.NettyReadBufferFactory;
import io.micronaut.context.ApplicationContext;
import io.micronaut.http.annotation.Body;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.Post;
import io.micronaut.http.body.stream.AvailableByteArrayBody;
import io.micronaut.http.client.exceptions.ReadTimeoutException;
import io.micronaut.http.client.netty.DefaultHttpClient;
import io.micronaut.runtime.server.EmbeddedServer;
import io.netty.buffer.ByteBuf;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.reactivestreams.Publisher;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;

class NettyHttpClientTest {
    @Test
    void clientScopesCloseOnlyTheirOwnTransports() {
        NettyHttpProvider provider = new NettyHttpProvider();
        try (NettyHttpClient outside = (NettyHttpClient) provider.newBuilder().baseUri("http://localhost").build()) {
            NettyHttpClient outer;
            try (var outerScope = NettyHttpProvider.openClientScope()) {
                outer = (NettyHttpClient) provider.newBuilder().baseUri("http://localhost").build();
                NettyHttpClient inner;
                try (var innerScope = NettyHttpProvider.openClientScope()) {
                    inner = (NettyHttpClient) provider.newBuilder().baseUri("http://localhost").build();
                }
                Assertions.assertTrue(inner.blockingIoExecutor.isShutdown());
                Assertions.assertFalse(((DefaultHttpClient) inner.upstreamHttpClient).isRunning());
                Assertions.assertTrue(((DefaultHttpClient) outer.upstreamHttpClient).isRunning());
            }
            Assertions.assertTrue(outer.blockingIoExecutor.isShutdown());
            Assertions.assertFalse(((DefaultHttpClient) outer.upstreamHttpClient).isRunning());
            Assertions.assertTrue(((DefaultHttpClient) outside.upstreamHttpClient).isRunning());
        }
    }

    @Test
    void clientScopesRejectOutOfOrderClosure() {
        NettyHttpProvider provider = new NettyHttpProvider();
        try (var outer = NettyHttpProvider.openClientScope()) {
            NettyHttpClient innerClient;
            try (var inner = NettyHttpProvider.openClientScope()) {
                Assertions.assertThrows(IllegalStateException.class, outer::close);
                innerClient = (NettyHttpClient) provider.newBuilder().baseUri("http://localhost").build();
            }
            Assertions.assertTrue(innerClient.blockingIoExecutor.isShutdown());

            var outerClient = (NettyHttpClient) provider.newBuilder().baseUri("http://localhost").build();
            outer.close();
            Assertions.assertTrue(outerClient.blockingIoExecutor.isShutdown());

            NettyHttpClient nextClient;
            try (var next = NettyHttpProvider.openClientScope()) {
                outer.close();
                nextClient = (NettyHttpClient) provider.newBuilder().baseUri("http://localhost").build();
            }
            Assertions.assertTrue(nextClient.blockingIoExecutor.isShutdown());
        }
    }

    @Test
    void clientScopeLeavesManagedTransportRunning() {
        var executor = Executors.newSingleThreadExecutor();
        try (var transport = DefaultHttpClient.builder().build()) {
            var managed = new ManagedNettyHttpProvider(transport, executor, null);
            try (var scope = NettyHttpProvider.openClientScope()) {
                var client = (NettyHttpClient) new NettyHttpProvider().newBuilder()
                    .property(NettyClientProperties.MANAGED_PROVIDER, managed)
                    .baseUri("http://localhost")
                    .build();
                Assertions.assertSame(transport, client.upstreamHttpClient);
            }
            Assertions.assertTrue(transport.isRunning());
            Assertions.assertFalse(executor.isShutdown());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    public void simple() throws Exception {
        Map<String, Object> properties = new java.util.HashMap<>();
        properties.put("micronaut.server.port", "-1");
        ApplicationContext ctx = ApplicationContext.run(properties);
        EmbeddedServer embeddedServer = ctx.getBean(EmbeddedServer.class);
        embeddedServer.start();

        try (HttpClient client = new NettyHttpClientBuilder(null)
                .baseUri(embeddedServer.getURI())
                .build()) {
            Map body = client.createRequest(Method.GET)
                    .appendPathPart("/foo")
                    .execute().toCompletableFuture().get()
                    .body(Map.class).toCompletableFuture().get();
            Map<String, String> expected = new java.util.HashMap<>();
            expected.put("foo", "bar");
            Assertions.assertEquals(expected, body);
        }
        embeddedServer.close();
        ctx.close();
    }

    @Test
    public void echoStreams() throws Exception {
        Map<String, Object> properties = new java.util.HashMap<>();
        properties.put("micronaut.server.port", "8080");
        ApplicationContext ctx = ApplicationContext.run(properties);
        EmbeddedServer embeddedServer = ctx.getBean(EmbeddedServer.class);
        embeddedServer.start();

        try (HttpClient client = new NettyHttpClientBuilder(null)
                .baseUri(embeddedServer.getURI())
                .build()) {
            InputStream responseStream = client.createRequest(Method.POST)
                    .appendPathPart("/echoChunked")
                    .body(new ByteArrayInputStream("abcdef".getBytes(StandardCharsets.UTF_8)))
                    .execute().toCompletableFuture().get()
                    .streamBody().toCompletableFuture().get();
            Assertions.assertEquals("abcdef", new String(toByteArray(responseStream, 6), StandardCharsets.UTF_8));
        }
        embeddedServer.close();
        ctx.close();
    }

    private static byte[] toByteArray(InputStream stream, int n) throws IOException {
        byte[] b = new byte[n];
        for (int i = 0; i < n;) {
            int k = stream.read(b, i, n - i);
            if (k == -1) {
                throw new EOFException();
            }
            i += k;
        }
        return b;
    }

    @Test
    public void echoText() throws Exception {
        Map<String, Object> properties = new java.util.HashMap<>();
        properties.put("micronaut.server.port", "-1");
        ApplicationContext ctx = ApplicationContext.run(properties);
        EmbeddedServer embeddedServer = ctx.getBean(EmbeddedServer.class);
        embeddedServer.start();

        try (HttpClient client = new NettyHttpClientBuilder(null)
                .baseUri(embeddedServer.getURI())
                .build()) {
            String response = client.createRequest(Method.POST)
                    .appendPathPart("/echo")
                    .body("abcdef")
                    .execute().toCompletableFuture().get()
                    .textBody().toCompletableFuture().get();
            Assertions.assertEquals("abcdef", response);
        }
        embeddedServer.close();
        ctx.close();
    }

    @Test
    public void executedCopiesReleaseBody() throws Exception {
        Map<String, Object> properties = new java.util.HashMap<>();
        properties.put("micronaut.server.port", "-1");
        ApplicationContext ctx = ApplicationContext.run(properties);
        EmbeddedServer embeddedServer = ctx.getBean(EmbeddedServer.class);
        embeddedServer.start();

        try (HttpClient client = new NettyHttpClientBuilder(null)
                .baseUri(embeddedServer.getURI())
                .build()) {
            HttpRequest request = client.createRequest(Method.POST)
                    .appendPathPart("/echo")
                    .body("abcdef");
            ByteBuf root = bodyRoot(request);
            int initialRefCnt = root.refCnt();

            // like the OCI SDK ClientCall, execute copies and never discard them
            for (int i = 0; i < 5; i++) {
                try (HttpResponse response = request.copy().execute().toCompletableFuture().get()) {
                    Assertions.assertEquals("abcdef", response.textBody().toCompletableFuture().get());
                }
            }

            Assertions.assertEquals(initialRefCnt, root.refCnt());
            request.discard();
            Assertions.assertEquals(0, root.refCnt());
        } finally {
            embeddedServer.close();
            ctx.close();
        }
    }

    @Test
    public void interceptorFailureReleasesBody() throws Exception {
        IllegalStateException failure = new IllegalStateException("signing failed");
        try (HttpClient client = new NettyHttpClientBuilder(null)
                .baseUri(java.net.URI.create("http://localhost:1"))
                .registerRequestInterceptor(0, r -> {
                    throw failure;
                })
                .build()) {
            HttpRequest request = client.createRequest(Method.POST)
                    .appendPathPart("/echo")
                    .body("abcdef");
            ByteBuf root = bodyRoot(request);
            int initialRefCnt = root.refCnt();

            // like the OCI SDK ClientCall, execute copies and never discard them when execute() throws
            for (int i = 0; i < 5; i++) {
                HttpRequest copy = request.copy();
                Assertions.assertSame(failure, Assertions.assertThrows(IllegalStateException.class, copy::execute));
            }

            Assertions.assertEquals(initialRefCnt, root.refCnt());
            request.discard();
            Assertions.assertEquals(0, root.refCnt());
        }
    }

    private static ByteBuf bodyRoot(HttpRequest request) throws ReflectiveOperationException {
        Field field = MicronautHttpRequest.class.getDeclaredField("byteBody");
        field.setAccessible(true);
        AvailableByteArrayBody body = (AvailableByteArrayBody) field.get(request);
        ByteBuf duplicate = NettyReadBufferFactory.toByteBuf(body.peek().duplicate());
        ByteBuf root = duplicate.unwrap();
        duplicate.release();
        return root;
    }

    @Test
    public void readTimeoutText() throws Exception {
        Map<String, Object> properties = new java.util.HashMap<>();
        properties.put("micronaut.server.port", "-1");
        ApplicationContext ctx = ApplicationContext.run(properties);
        EmbeddedServer embeddedServer = ctx.getBean(EmbeddedServer.class);
        embeddedServer.start();

        // With read timeout 1 millis, call endpoint working 2 or more millis
        // should fail
        try (HttpClient client = new NettyHttpClientBuilder(null)
            .property(StandardClientProperties.READ_TIMEOUT, Duration.ofMillis(1))
            .baseUri(embeddedServer.getURI())
            .build()) {
            CompletionStage<HttpResponse> result = client.createRequest(Method.GET)
                .appendPathPart("/slow")
                .execute()
                .exceptionally(e -> {
                    if (e instanceof CompletionException) {
                        e = e.getCause();
                    }
                    Assertions.assertInstanceOf(ReadTimeoutException.class, e);
                    return null;
                });
            Assertions.assertNull(result.toCompletableFuture().get());
        }
        embeddedServer.close();
        ctx.close();
    }

    @Controller
    public static class Ctrl {
        @Get("/foo")
        public String getFoo() {
            return "{\"foo\":\"bar\"}";
        }

        @Post("/echo")
        public String echo(@Body String body) {
            return body;
        }

        @Post("/echoChunked")
        public Publisher<byte[]> echoChunked(@Body Publisher<byte[]> body) {
            return body;
        }

        @Get("/slow")
        public String getSlow() throws Exception {
            // For test with read timeout of 1ms
            Thread.sleep(2);
            return "slow_response";
        }
    }
}
