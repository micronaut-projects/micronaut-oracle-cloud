package io.micronaut.oraclecloud.httpclient.netty;

import com.oracle.bmc.http.client.HttpClient;
import com.oracle.bmc.http.client.HttpProvider;
import com.oracle.bmc.http.client.HttpResponse;
import com.oracle.bmc.http.client.Method;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.annotation.Requires;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.runtime.server.EmbeddedServer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

class ManagedHttpVersionTest {

    @Test
    void defaults() throws Exception {
        assertHttpVersion("HTTP_2_0", "oci", true, Map.of());
        assertHttpVersion("HTTP_1_1", "oci", false, Map.of());
    }

    @Test
    void alpnModes() throws Exception {
        assertHttpVersion("HTTP_1_1", "oci", true, Map.of("oci.client.alpn-modes", "http/1.1"));
    }

    @Test
    void httpVersion() throws Exception {
        assertHttpVersion("HTTP_1_1", "oci", true, Map.of("oci.client.http-version", "1.1"));
    }

    @Test
    void plaintextMode() throws Exception {
        assertHttpVersion("HTTP_2_0", "oci", false, Map.of("oci.client.plaintext-mode", "H2C_PRIOR_KNOWLEDGE"));
    }

    @Test
    void serviceClient() throws Exception {
        assertHttpVersion("HTTP_1_1", "custom", true, Map.of(
            "oci.clients.custom.ssl.insecure-trust-all-certificates", true,
            "oci.clients.custom.alpn-modes", "http/1.1"));
    }

    @Test
    void micronautServiceClient() throws Exception {
        assertHttpVersion("HTTP_1_1", "custom", true, Map.of(
            "micronaut.http.services.custom.ssl.enabled", true,
            "micronaut.http.services.custom.ssl.insecure-trust-all-certificates", true,
            "micronaut.http.services.custom.alpn-modes", "http/1.1"));
    }

    @Test
    void serviceWithoutConfigurationUsesDefaultHttpClientConfiguration() throws Exception {
        assertHttpVersion("HTTP_1_1", "other", true, Map.of(
            "micronaut.http.client.alpn-modes", "http/1.1",
            "oci.client.alpn-modes", "h2"));
    }

    private static void assertHttpVersion(String expectedVersion, String serviceId, boolean tls, Map<String, Object> clientConfiguration) throws Exception {
        Map<String, Object> configuration = new HashMap<>(Map.of(
            "spec.name", "ManagedHttpVersionTest",
            "micronaut.server.http-version", "2.0",
            "micronaut.server.ssl.enabled", tls,
            "micronaut.server.ssl.build-self-signed", tls,
            "micronaut.server.ssl.port", -1,
            "micronaut.http.client.ssl.insecure-trust-all-certificates", true,
            "oci.client.ssl.insecure-trust-all-certificates", true
        ));
        configuration.putAll(clientConfiguration);

        try (ApplicationContext ctx = ApplicationContext.run(configuration);
             EmbeddedServer server = ctx.getBean(EmbeddedServer.class).start();
             HttpClient client = ctx.getBean(HttpProvider.class).newBuilder()
                 .property(NettyClientProperties.SERVICE_ID, serviceId)
                 .baseUri(server.getURI())
                 .build();
             HttpResponse response = client.createRequest(Method.GET).appendPathPart("/http-version")
                 .execute().toCompletableFuture().get(30, TimeUnit.SECONDS)) {
            Assertions.assertEquals(expectedVersion, response.textBody().toCompletableFuture().get(30, TimeUnit.SECONDS));
        }
    }

    @Controller
    @Requires(property = "spec.name", value = "ManagedHttpVersionTest")
    static class VersionController {
        @Get("/http-version")
        String version(HttpRequest<?> request) {
            return request.getHttpVersion().name();
        }
    }
}
