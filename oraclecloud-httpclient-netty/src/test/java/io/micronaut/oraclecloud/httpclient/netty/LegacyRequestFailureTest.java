package io.micronaut.oraclecloud.httpclient.netty;

import com.oracle.bmc.http.client.HttpClient;
import com.oracle.bmc.http.client.HttpProvider;
import com.oracle.bmc.http.client.HttpRequest;
import com.oracle.bmc.http.client.HttpResponse;
import com.oracle.bmc.http.client.Method;
import io.micronaut.context.ApplicationContext;
import io.micronaut.http.client.exceptions.NoHostException;
import io.netty.buffer.ByteBuf;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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

    @Test
    void streamFailureReleasesPartialBuffer() throws Exception {
        AtomicReference<HttpRequest> request = new AtomicReference<>();
        AtomicReference<ByteBuf> buffered = new AtomicReference<>();
        InputStream failing = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("read failed");
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                ByteBuf body = immediateBody(request.get());
                if (body == null || body.isReadable()) {
                    // fail after a partial read
                    buffered.set(body);
                    return read();
                }
                b[off] = 'a';
                return 1;
            }
        };
        try (ApplicationContext ctx = ApplicationContext.run(Map.of("oci.netty.legacy-netty-client", true));
             HttpClient client = ctx.getBean(HttpProvider.class).newBuilder()
                 .baseUri(refusingUri())
                 .build()) {
            request.set(client.createRequest(Method.POST).body(failing));

            ExecutionException e = assertThrows(ExecutionException.class, () -> request.get().execute().toCompletableFuture().get());
            assertInstanceOf(UncheckedIOException.class, e.getCause());
            assertNotNull(buffered.get());
            assertEquals(0, buffered.get().refCnt());
        }
    }

    @Test
    void connectionSetupFailureReleasesBody() throws Exception {
        try (ApplicationContext ctx = ApplicationContext.run(Map.of("oci.netty.legacy-netty-client", true));
             HttpClient client = ctx.getBean(HttpProvider.class).newBuilder()
                 .baseUri(URI.create("http:/no-host"))
                 .build()) {
            HttpRequest request = client.createRequest(Method.POST).body("abcdef");
            ByteBuf body = immediateBody(request);

            HttpRequest copy = request.copy();
            assertThrows(NoHostException.class, copy::execute);
            assertEquals(1, body.refCnt());

            request.discard();
            assertEquals(0, body.refCnt());
        }
    }

    @Test
    void invalidUriReleasesBody() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
             ApplicationContext ctx = ApplicationContext.run(Map.of("oci.netty.legacy-netty-client", true));
             HttpClient client = ctx.getBean(HttpProvider.class).newBuilder()
                 .baseUri(URI.create("http://127.0.0.1:" + server.getLocalPort()))
                 .build()) {
            HttpRequest request = client.createRequest(Method.POST)
                .appendPathPart("/not a valid path")
                .body("abcdef");
            ByteBuf body = immediateBody(request);

            // the URI is only parsed once the connection is established
            ExecutionException e = assertThrows(ExecutionException.class, () -> request.copy().execute().toCompletableFuture().get());
            assertInstanceOf(IllegalArgumentException.class, e.getCause());
            assertEquals(1, body.refCnt());

            request.discard();
            assertEquals(0, body.refCnt());
        }
    }

    @Test
    void continueSendsAndReleasesBody() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
             ApplicationContext ctx = ApplicationContext.run(Map.of("oci.netty.legacy-netty-client", true));
             HttpClient client = ctx.getBean(HttpProvider.class).newBuilder()
                 .baseUri(URI.create("http://127.0.0.1:" + server.getLocalPort()))
                 .build()) {
            server.setSoTimeout(10_000);
            HttpRequest request = client.createRequest(Method.POST)
                .header("Expect", "100-continue")
                .body("abcdef");
            ByteBuf body = immediateBody(request);

            CompletableFuture<HttpResponse> future = request.copy().execute().toCompletableFuture();
            try (Socket socket = server.accept()) {
                socket.setSoTimeout(10_000);
                BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                while (!reader.readLine().isEmpty()) {
                    // skip the request head
                }
                // the copy must hold on to the body until the server asks for it
                assertFalse(reader.ready());
                assertEquals(2, body.refCnt());
                socket.getOutputStream().write("HTTP/1.1 100 Continue\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                char[] received = new char[6];
                for (int n = 0; n < received.length;) {
                    int read = reader.read(received, n, received.length - n);
                    assertNotEquals(-1, read);
                    n += read;
                }
                assertEquals("abcdef", new String(received));
                socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                try (HttpResponse response = future.get()) {
                    assertEquals(200, response.status());
                }
            }
            assertEquals(1, body.refCnt());

            request.discard();
            assertEquals(0, body.refCnt());
        }
    }

    @Test
    void finalResponseInsteadOfContinueReleasesBody() throws Exception {
        checkMissingContinue("HTTP/1.1 417 Expectation Failed\r\nContent-Length: 0\r\n\r\n");
    }

    @Test
    void closeInsteadOfContinueReleasesBody() throws Exception {
        checkMissingContinue("");
    }

    private static void checkMissingContinue(String response) throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
             ApplicationContext ctx = ApplicationContext.run(Map.of("oci.netty.legacy-netty-client", true));
             HttpClient client = ctx.getBean(HttpProvider.class).newBuilder()
                 .baseUri(URI.create("http://127.0.0.1:" + server.getLocalPort()))
                 .build()) {
            server.setSoTimeout(10_000);
            HttpRequest request = client.createRequest(Method.POST)
                .header("Expect", "100-continue")
                .body("abcdef");
            ByteBuf body = immediateBody(request);

            CompletableFuture<HttpResponse> future = request.copy().execute().toCompletableFuture();
            try (Socket socket = server.accept()) {
                socket.setSoTimeout(10_000);
                BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                while (!reader.readLine().isEmpty()) {
                    // skip the request head
                }
                socket.getOutputStream().write(response.getBytes(StandardCharsets.US_ASCII));
            }

            if (response.isEmpty()) {
                assertThrows(ExecutionException.class, future::get);
            } else {
                try (HttpResponse r = future.get()) {
                    assertEquals(417, r.status());
                }
            }
            // the body is released just after the response future completes
            for (int i = 0; i < 500 && body.refCnt() > 1; i++) {
                Thread.sleep(10);
            }
            assertEquals(1, body.refCnt());

            request.discard();
            assertEquals(0, body.refCnt());
        }
    }

    private static URI refusingUri() throws Exception {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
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
