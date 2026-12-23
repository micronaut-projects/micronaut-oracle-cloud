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
import io.micronaut.http.ByteBodyHttpResponse;
import io.micronaut.http.client.DefaultHttpClientConfiguration;
import io.micronaut.http.client.HttpClientConfiguration;
import io.micronaut.http.client.HttpVersionSelection;
import io.micronaut.http.client.RawHttpClient;
import io.micronaut.http.client.RawHttpClientRegistry;
import io.micronaut.inject.qualifiers.Qualifiers;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.Timeout;
import reactor.core.publisher.Mono;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
        return Stream.of("unmanaged", "managed", "http-services", "service", "service-http-services", "service-unconfigured", "legacy").flatMap(client ->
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
            "service", "oci.clients.custom",
            "service-http-services", "micronaut.http.services.custom"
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
        return Stream.of("managed", "http-services", "service", "service-http-services", "service-unconfigured").map(client -> DynamicTest.dynamicTest(client, () -> {
            try (Servers servers = new Servers(307)) {
                Map<String, Object> properties = properties(client);
                properties.put("micronaut.http.client.follow-redirects", true);
                Assertions.assertEquals("307", send(client, properties, servers, "GET"));
                Assertions.assertEquals(List.of(), servers.received);
            }
        }));
    }

    @Test
    void camelCasePropertyIsRespected() throws Exception {
        try (Servers servers = new Servers(307)) {
            Assertions.assertEquals("200", send("service-http-services",
                Map.of("micronaut.http.services.custom.followRedirects", true), servers, "GET"));
        }
    }

    @Test
    void otherClientsStillFollowRedirects() throws Exception {
        try (Servers servers = new Servers(307);
             ApplicationContext ctx = ApplicationContext.run(Map.of(
                 "micronaut.http.services.custom.read-timeout", "20s",
                 "micronaut.http.services.other.read-timeout", "20s"))) {
            for (String id : List.of("custom", "unconfigured")) {
                ctx.getBean(HttpProvider.class).newBuilder().property(NettyClientProperties.SERVICE_ID, id)
                    .baseUri(servers.uri()).build().close();
            }

            Assertions.assertTrue(ctx.getBean(HttpClientConfiguration.class).isFollowRedirects());
            Assertions.assertTrue(ctx.getBean(DefaultHttpClientConfiguration.class).isFollowRedirects());
            RawHttpClient other = ctx.getBean(RawHttpClientRegistry.class).getRawClient(
                HttpVersionSelection.forClientConfiguration(new DefaultHttpClientConfiguration()), "other", null);
            var response = Mono.from(other.exchange(io.micronaut.http.HttpRequest.GET(servers.uri()), null, null))
                .block(Duration.ofSeconds(20));
            Assertions.assertEquals(200, response.code());
            ((ByteBodyHttpResponse<?>) response).close();
        }
    }

    @Test
    void concurrentClientsForUnconfiguredServiceKeepGlobalSettings() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(8);
        try (ApplicationContext ctx = ApplicationContext.run(Map.of(
            "micronaut.http.client.read-timeout", "17s",
            "micronaut.http.client.decompression-enabled", false,
            "micronaut.http.client.pool.max-pending-acquires", 7))) {
            HttpProvider provider = ctx.getBean(HttpProvider.class);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    provider.newBuilder().property(NettyClientProperties.SERVICE_ID, "custom").baseUri("http://localhost").build().close();
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(20, TimeUnit.SECONDS);
            }

            HttpClientConfiguration configuration = ctx.getBean(HttpClientConfiguration.class, Qualifiers.byName("custom"));
            Assertions.assertFalse(configuration.isFollowRedirects());
            Assertions.assertEquals(Duration.ofSeconds(17), configuration.getReadTimeout().orElseThrow());
            Assertions.assertFalse(configuration.isDecompressionEnabled());
            Assertions.assertEquals(7, configuration.getConnectionPoolConfiguration().getMaxPendingAcquires());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void legacyClientNeverFollowsRedirects() throws Exception {
        try (Servers servers = new Servers(307)) {
            Map<String, Object> properties = properties("legacy");
            properties.put("oci.client.follow-redirects", true);
            Assertions.assertEquals("307", send("legacy", properties, servers, "GET"));
            Assertions.assertEquals(List.of(), servers.received);
        }
    }

    /**
     * Runs the transport in a class loader without micronaut-oraclecloud-common, which is an optional dependency.
     */
    @Test
    void redirectIsNotFollowedWithoutCommonModule() throws Exception {
        List<URL> classpath = new ArrayList<>();
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            if (!entry.contains("oraclecloud-common")) {
                classpath.add(new File(entry).toURI().toURL());
            }
        }
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        try (Servers servers = new Servers(307);
             URLClassLoader loader = new URLClassLoader(classpath.toArray(new URL[0]), ClassLoader.getPlatformClassLoader())) {
            thread.setContextClassLoader(loader);
            Assertions.assertThrows(ClassNotFoundException.class,
                () -> loader.loadClass("io.micronaut.oraclecloud.core.OracleCloudClientConfigurationProperties"));
            var run = loader.loadClass(TransportOnly.class.getName()).getDeclaredMethod("run", String.class);
            run.setAccessible(true);
            Assertions.assertEquals("307 true", run.invoke(null, servers.uri()));
            Assertions.assertEquals(List.of(), servers.received);
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    static final class TransportOnly {
        static String run(String uri) throws Exception {
            try (ApplicationContext ctx = ApplicationContext.run(Map.of("micronaut.http.client.read-timeout", "20s"));
                 HttpClient client = ctx.getBean(HttpProvider.class).newBuilder().baseUri(uri).build();
                 HttpResponse response = client.createRequest(Method.GET).appendPathPart("/start")
                     .execute().toCompletableFuture().get(20, TimeUnit.SECONDS)) {
                return response.status() + " " + ctx.getBean(HttpClientConfiguration.class).isFollowRedirects();
            }
        }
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
        } else if (client.equals("service-http-services")) {
            properties.put("micronaut.http.services.custom.read-timeout", "20s");
        }
        return properties;
    }

    private static String send(String kind, Map<String, Object> properties, Servers servers, String method) throws Exception {
        try (ApplicationContext ctx = kind.equals("unmanaged") ? null : ApplicationContext.run(properties)) {
            HttpClientBuilder builder = (ctx == null ? new NettyHttpProvider() : ctx.getBean(HttpProvider.class)).newBuilder()
                .baseUri(servers.uri());
            if (kind.startsWith("service")) {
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
