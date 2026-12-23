package io.micronaut.oraclecloud.httpclient.netty;

import com.oracle.bmc.auth.SimpleAuthenticationDetailsProvider;
import com.oracle.bmc.http.client.HttpClient;
import com.oracle.bmc.http.client.HttpClientBuilder;
import com.oracle.bmc.http.client.HttpProvider;
import com.oracle.bmc.http.client.HttpRequest;
import com.oracle.bmc.http.client.HttpResponse;
import com.oracle.bmc.http.client.Method;
import com.oracle.bmc.http.client.StandardClientProperties;
import com.oracle.bmc.model.BmcException;
import com.oracle.bmc.objectstorage.ObjectStorageClient;
import com.oracle.bmc.objectstorage.requests.GetObjectRequest;
import com.oracle.bmc.objectstorage.requests.PutObjectRequest;
import com.sun.net.httpserver.HttpServer;
import io.micronaut.context.ApplicationContext;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * OCI SDK requests are signed for one host and path, so the client reports a redirect instead of following it.
 */
@Timeout(60)
class RedirectTest {
    private static final byte[] BODY = "redirect-test-body".getBytes(StandardCharsets.UTF_8);

    @TestFactory
    Stream<DynamicTest> redirectIsNotFollowed() {
        return Stream.of("unmanaged", "managed", "http-services", "service", "legacy").flatMap(client ->
            Stream.of(302, 307).flatMap(status ->
                Stream.of("GET", "PUT", "PUT_STREAM").map(method ->
                    DynamicTest.dynamicTest(client + " " + status + " " + method, () -> {
                        try (Servers servers = new Servers(status)) {
                            String result = send(client, properties(client), servers, method);
                            Assertions.assertEquals(List.of(), servers.received, "Requests the redirect target received");
                            Assertions.assertEquals(String.valueOf(status), result);
                        }
                    }))));
    }

    @TestFactory
    Stream<DynamicTest> redirectIsFollowedWhenConfigured() {
        return Map.of(
            "managed", "oci.client",
            "http-services", "micronaut.http.services.oci",
            "service", "oci.clients.custom"
        ).entrySet().stream().map(e -> DynamicTest.dynamicTest(e.getValue(), () -> {
            try (Servers servers = new Servers(307)) {
                Map<String, Object> properties = properties(e.getKey());
                properties.put(e.getValue() + ".follow-redirects", true);
                Assertions.assertEquals("200", send(e.getKey(), properties, servers, "GET"));
                Assertions.assertEquals(1, servers.received.size());
            }
        }));
    }

    @TestFactory
    Stream<DynamicTest> globalClientSettingDoesNotApply() {
        return Stream.of("managed", "http-services", "service").map(client -> DynamicTest.dynamicTest(client, () -> {
            try (Servers servers = new Servers(307)) {
                Map<String, Object> properties = properties(client);
                properties.put("micronaut.http.client.follow-redirects", true);
                Assertions.assertEquals("307", send(client, properties, servers, "GET"));
                Assertions.assertEquals(List.of(), servers.received);
            }
        }));
    }

    @TestFactory
    Stream<DynamicTest> objectStorageCallFailsOnRedirect() {
        return Stream.of(false, true).flatMap(managed ->
            Stream.of(302, 307).flatMap(status ->
                Stream.of("GET", "PUT").map(method ->
                    DynamicTest.dynamicTest((managed ? "managed " : "unmanaged ") + status + " " + method, () -> {
                        try (Servers servers = new Servers(status);
                             ApplicationContext ctx = managed ? ApplicationContext.run() : null;
                             ObjectStorageClient client = objectStorage(ctx, servers)) {
                            String outcome;
                            try {
                                outcome = "success " + (method.equals("PUT") ? put(client) : get(client));
                            } catch (BmcException e) {
                                outcome = "BmcException " + e.getStatusCode();
                            }
                            Assertions.assertEquals(List.of(), servers.received, "Requests the redirect target received");
                            Assertions.assertEquals("BmcException " + status, outcome);
                        }
                    }))));
    }

    private static int get(ObjectStorageClient client) {
        return client.getObject(GetObjectRequest.builder().namespaceName("n").bucketName("b").objectName("o")
            .build()).get__httpStatusCode__();
    }

    private static int put(ObjectStorageClient client) {
        return client.putObject(PutObjectRequest.builder().namespaceName("n").bucketName("b").objectName("o")
            .contentLength((long) BODY.length).putObjectBody(new ByteArrayInputStream(BODY))
            .build()).get__httpStatusCode__();
    }

    private static ObjectStorageClient objectStorage(ApplicationContext ctx, Servers servers) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        String pem = "-----BEGIN PRIVATE KEY-----\n"
            + Base64.getMimeEncoder().encodeToString(generator.generateKeyPair().getPrivate().getEncoded())
            + "\n-----END PRIVATE KEY-----\n";
        SimpleAuthenticationDetailsProvider auth = SimpleAuthenticationDetailsProvider.builder()
            .tenantId("tenant").userId("user").fingerprint("fingerprint")
            .privateKeySupplier(() -> new ByteArrayInputStream(pem.getBytes(StandardCharsets.US_ASCII)))
            .build();
        ObjectStorageClient.Builder builder = ObjectStorageClient.builder();
        if (ctx != null) {
            builder.httpProvider(ctx.getBean(HttpProvider.class));
        }
        return builder.endpoint(servers.uri()).build(auth);
    }

    private static Map<String, Object> properties(String client) {
        Map<String, Object> properties = new HashMap<>();
        if (client.equals("legacy")) {
            properties.put("oci.netty.legacy-netty-client", true);
        } else if (client.equals("service")) {
            properties.put("oci.clients.custom.read-timeout", "20s");
        } else if (client.equals("http-services")) {
            properties.put("micronaut.http.services.oci.read-timeout", "20s");
        }
        return properties;
    }

    private static String send(String kind, Map<String, Object> properties, Servers servers, String method) throws Exception {
        try (ApplicationContext ctx = kind.equals("unmanaged") ? null : ApplicationContext.run(properties)) {
            HttpClientBuilder builder = (ctx == null ? new NettyHttpProvider() : ctx.getBean(HttpProvider.class)).newBuilder()
                .baseUri(servers.uri());
            if (kind.equals("service")) {
                builder.property(NettyClientProperties.SERVICE_ID, "custom");
            }
            if (method.equals("PUT_STREAM")) {
                builder.property(StandardClientProperties.BUFFER_REQUEST, false);
            }
            String result;
            try (HttpClient client = builder.build()) {
                HttpRequest request = client.createRequest(method.equals("GET") ? Method.GET : Method.PUT)
                    .appendPathPart("/start");
                if (!method.equals("GET")) {
                    request.header("content-type", "application/octet-stream");
                    request.body(new ByteArrayInputStream(BODY), BODY.length);
                }
                try (HttpResponse response = request.execute().toCompletableFuture().get(20, TimeUnit.SECONDS)) {
                    result = String.valueOf(response.status());
                }
            }
            return result;
        }
    }

    /**
     * An origin that redirects to a second server, which records the requests it gets.
     */
    private static final class Servers implements AutoCloseable {
        final List<String> origin = new CopyOnWriteArrayList<>();
        final List<String> received = new CopyOnWriteArrayList<>();
        final int status;
        private final HttpServer first;
        private final HttpServer second;

        Servers(int status) throws IOException {
            this.status = status;
            second = start(received, 200, null);
            first = start(origin, status, "http://localhost:" + second.getAddress().getPort() + "/target");
        }

        String uri() {
            return "http://localhost:" + first.getAddress().getPort();
        }

        private static HttpServer start(List<String> log, int status, String location) throws IOException {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("localhost"), 0), 0);
            server.createContext("/", exchange -> {
                byte[] body = exchange.getRequestBody().readAllBytes();
                log.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath() + " body=" + body.length);
                if (location != null) {
                    exchange.getResponseHeaders().add("Location", location);
                }
                exchange.sendResponseHeaders(status, -1);
                exchange.close();
            });
            server.start();
            return server;
        }

        @Override
        public void close() {
            first.stop(0);
            second.stop(0);
        }
    }
}
