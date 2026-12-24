package io.micronaut.oraclecloud.httpclient.netty;

import com.oracle.bmc.http.client.HttpClient;
import com.oracle.bmc.http.client.HttpRequest;
import com.oracle.bmc.http.client.HttpResponse;
import com.oracle.bmc.http.client.Method;
import com.oracle.bmc.http.internal.ClientCall;
import com.oracle.bmc.model.BmcException;
import io.micronaut.buffer.netty.NettyReadBufferFactory;
import io.micronaut.http.ByteBodyHttpResponseWrapper;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.body.CloseableByteBody;
import io.micronaut.http.body.stream.AvailableByteArrayBody;
import io.micronaut.http.netty.body.NettyByteBodyFactory;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufAllocator;
import io.netty.buffer.PooledByteBufAllocator;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Sinks;

import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that the buffered body of an error response can be read repeatedly, and is released by whoever handles the
 * response last.
 */
@Timeout(60)
class MicronautHttpResponseTest {
    private static final String ERROR = "{\"code\":\"NotAuthenticated\",\"message\":\"expired\"}";

    private NettyHttpClient client;

    @BeforeEach
    void createClient() {
        client = (NettyHttpClient) new NettyHttpProvider().newBuilder().baseUri(URI.create("http://127.0.0.1:1")).build();
    }

    @AfterEach
    void closeClient() {
        client.close();
    }

    @Test
    void repeatedReads() throws Exception {
        ByteBuf content = buffer("[" + ERROR + "]");
        MicronautHttpResponse response = response(401, "application/json", body(content));
        get(response.bufferBody());
        assertEquals(1, content.refCnt());

        ExecutionException e = assertThrows(ExecutionException.class, () -> get(response.body(Map.class)));
        assertInstanceOf(java.io.IOException.class, e.getCause());
        for (int i = 0; i < 2; i++) {
            assertEquals("[" + ERROR + "]", get(response.textBody()));
            assertEquals(List.of(Map.of("code", "NotAuthenticated", "message", "expired")), get(response.listBody(Map.class)));
            try (InputStream stream = get(response.streamBody())) {
                assertEquals("[" + ERROR + "]", new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        assertEquals(1, content.refCnt());

        response.close();
        assertEquals(0, content.refCnt());
        response.close();
        assertEquals(0, content.refCnt());
    }

    @Test
    void emptyBody() throws Exception {
        ByteBuf content = buffer("");
        MicronautHttpResponse response = response(401, "application/json", body(content));
        get(response.bufferBody());
        assertNull(get(response.body(Map.class)));
        assertEquals("", get(response.textBody()));
        response.close();
        assertEquals(0, content.refCnt());
    }

    @Test
    void unclosedResponseDoesNotHoldBuffer() throws Exception {
        // the SDK does not close successful responses
        String message = "x".repeat(10_000);
        String json = "{\"message\":\"" + message + "\"}";
        ByteBuf content = buffer(json);
        MicronautHttpResponse response = response(200, "application/json", body(content));
        assertEquals(Map.of("message", message), get(response.body(Map.class)));
        assertEquals(0, content.refCnt());
        assertEquals(json, get(response.textBody()));
    }

    @Test
    void closeBeforeBodyArrives() {
        EmbeddedChannel channel = new EmbeddedChannel();
        Sinks.Many<ByteBuf> sink = Sinks.many().unicast().onBackpressureBuffer();
        MicronautHttpResponse response = response(401, "application/json", new NettyByteBodyFactory(channel).adaptNetty(sink.asFlux()));
        CompletableFuture<?> buffered = response.bufferBody();
        channel.runPendingTasks();
        ByteBuf first = buffer("{\"code\":");
        sink.tryEmitNext(first).orThrow();
        channel.runPendingTasks();
        assertFalse(buffered.isDone());

        response.close();
        response.close();

        ByteBuf second = buffer("1}");
        sink.tryEmitNext(second).orThrow();
        sink.tryEmitComplete().orThrow();
        channel.runPendingTasks();
        assertTrue(buffered.isDone());
        assertEquals(0, first.refCnt());
        assertEquals(0, second.refCnt());
        channel.finishAndReleaseAll();
    }

    @Test
    void sdkReadsJson() {
        ByteBuf content = buffer(ERROR);
        BmcException e = assertInstanceOf(BmcException.class, callFailure(response(401, "application/json", body(content)), content));
        assertEquals(401, e.getStatusCode());
        assertEquals("NotAuthenticated", e.getServiceCode());
    }

    @Test
    void sdkReadsInvalidJson() {
        // the SDK reads the text after it could not parse the JSON
        ByteBuf content = buffer("{expired");
        BmcException e = assertInstanceOf(BmcException.class, callFailure(response(401, "application/json", body(content)), content));
        assertEquals(401, e.getStatusCode());
        assertTrue(e.getMessage().contains("Unable to parse error response: {expired"), e.getMessage());
    }

    @Test
    void sdkReadsText() {
        ByteBuf content = buffer("expired");
        BmcException e = assertInstanceOf(BmcException.class, callFailure(response(401, "text/plain", body(content)), content));
        assertEquals(401, e.getStatusCode());
        assertTrue(e.getMessage().contains("Response body: expired"), e.getMessage());
    }

    @Test
    void overflow() throws Exception {
        client.close();
        ByteBuf content = buffer(ERROR);
        try (AutoCloseable ignored = AsyncTokenRefreshEventLoopTest.fillFallback()) {
            Throwable e = callFailure(response(401, "application/json", body(content)), content);
            while (e.getCause() != null) {
                e = e.getCause();
            }
            assertInstanceOf(RejectedExecutionException.class, e);
        }
    }

    @Test
    void cancelledCall() throws Exception {
        for (int status : new int[]{200, 401}) {
            ByteBuf content = buffer(ERROR);
            CompletableFuture<HttpResponse> stage = new CompletableFuture<>();
            assertTrue(client.offload(stage, null).toCompletableFuture().cancel(false));
            stage.complete(response(status, "application/json", body(content)));
            assertReleased(content);
        }
    }

    /**
     * Send a request with the SDK that is answered with the given response.
     */
    private Throwable callFailure(MicronautHttpResponse response, ByteBuf content) {
        HttpClient fakeClient = (HttpClient) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{HttpClient.class}, (proxy, method, args) ->
            method.getName().equals("createRequest") ? request(client.createRequest((Method) args[0]), response) : method.invoke(client, args));
        ExecutionException e = assertThrows(ExecutionException.class, () -> ClientCall.builder(fakeClient, new ManagedBlockingTest.FakeRequest(), ManagedBlockingTest.FakeResponse.Builder::new)
            .logger(LoggerFactory.getLogger(MicronautHttpResponseTest.class), "test")
            .method(Method.GET)
            .appendPathPart("/")
            .callAsync(null)
            .get(10, TimeUnit.SECONDS));
        // the SDK closes the response before it completes the call
        assertReleased(content);
        return e.getCause();
    }

    private HttpRequest request(HttpRequest delegate, MicronautHttpResponse response) {
        return (HttpRequest) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{HttpRequest.class}, (proxy, method, args) -> {
            if (method.getName().equals("execute")) {
                return client.offload(CompletableFuture.completedFuture(response), null);
            }
            try {
                Object result = method.invoke(delegate, args);
                return result instanceof HttpRequest ? proxy : result;
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
    }

    private static void assertReleased(ByteBuf content) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (content.refCnt() != 0 && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        assertEquals(0, content.refCnt());
    }

    private MicronautHttpResponse response(int status, String contentType, CloseableByteBody body) {
        return new MicronautHttpResponse(
            client.jsonMapper,
            ByteBodyHttpResponseWrapper.wrap(io.micronaut.http.HttpResponse.status(HttpStatus.valueOf(status)).header("Content-Type", contentType), body),
            null);
    }

    private static CloseableByteBody body(ByteBuf content) {
        return AvailableByteArrayBody.create(NettyReadBufferFactory.of(ByteBufAllocator.DEFAULT).adapt(content));
    }

    private static ByteBuf buffer(String content) {
        // not Unpooled, which returns a shared empty buffer
        return PooledByteBufAllocator.DEFAULT.buffer(16).writeBytes(content.getBytes(StandardCharsets.UTF_8));
    }

    private static <T> T get(CompletionStage<T> stage) throws Exception {
        return stage.toCompletableFuture().get(10, TimeUnit.SECONDS);
    }
}
