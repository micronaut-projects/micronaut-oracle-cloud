package io.micronaut.oraclecloud.httpclient.netty;

import com.oracle.bmc.http.client.HttpClient;
import com.oracle.bmc.http.client.HttpProvider;
import com.oracle.bmc.http.client.HttpRequest;
import com.oracle.bmc.http.client.Method;
import io.micronaut.context.ApplicationContext;
import io.netty.buffer.ByteBuf;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Timeout(30)
class LegacyRequestFailureTest {

    @Test
    void connectFailureReleasesBody() throws Exception {
        try (ApplicationContext ctx = ApplicationContext.run(Map.of("oci.netty.legacy-netty-client", true));
             HttpClient client = ctx.getBean(HttpProvider.class).newBuilder()
                 .baseUri(refusingUri())
                 .build()) {
            HttpRequest request = client.createRequest(Method.POST).body("abcdef");
            ByteBuf body = immediateBody(request);

            // like the OCI SDK ClientCall, execute copies and never discard them
            for (int i = 0; i < 3; i++) {
                HttpRequest copy = request.copy();
                assertThrows(ExecutionException.class, () -> copy.execute().toCompletableFuture().get());
                assertEquals(1, body.refCnt());
            }

            request.discard();
            assertEquals(0, body.refCnt());
        }
    }

    @Test
    void connectFailureReleasesBufferedStream() throws Exception {
        AtomicReference<ByteBuf> buffered = new AtomicReference<>();
        try (ApplicationContext ctx = ApplicationContext.run(Map.of("oci.netty.legacy-netty-client", true));
             HttpClient client = ctx.getBean(HttpProvider.class).newBuilder()
                 .baseUri(refusingUri())
                 // interceptors run after the stream has been buffered
                 .registerRequestInterceptor(0, r -> buffered.set(immediateBody(r)))
                 .build()) {
            HttpRequest request = client.createRequest(Method.POST)
                .body(new ByteArrayInputStream("abcdef".getBytes(StandardCharsets.UTF_8)));

            assertThrows(ExecutionException.class, () -> request.execute().toCompletableFuture().get());
            assertEquals(0, buffered.get().refCnt());
        }
    }

    @Test
    void interceptorFailureReleasesBody() throws Exception {
        IllegalStateException failure = new IllegalStateException("signing failed");
        try (ApplicationContext ctx = ApplicationContext.run(Map.of("oci.netty.legacy-netty-client", true));
             HttpClient client = ctx.getBean(HttpProvider.class).newBuilder()
                 .baseUri(refusingUri())
                 .registerRequestInterceptor(0, r -> {
                     throw failure;
                 })
                 .build()) {
            HttpRequest request = client.createRequest(Method.POST).body("abcdef");
            ByteBuf body = immediateBody(request);

            for (int i = 0; i < 3; i++) {
                HttpRequest copy = request.copy();
                assertSame(failure, assertThrows(IllegalStateException.class, copy::execute));
                assertEquals(1, body.refCnt());
            }

            request.discard();
            assertEquals(0, body.refCnt());
        }
    }

    private static URI refusingUri() throws Exception {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return URI.create("http://127.0.0.1:" + socket.getLocalPort());
        }
    }

    private static ByteBuf immediateBody(HttpRequest request) {
        try {
            Field field = NettyHttpRequest.class.getDeclaredField("immediateBody");
            field.setAccessible(true);
            return (ByteBuf) field.get(request);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
