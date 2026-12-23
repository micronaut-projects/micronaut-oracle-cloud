package io.micronaut.oraclecloud.httpclient.netty;

import com.oracle.bmc.http.client.HttpClient;
import com.oracle.bmc.http.client.HttpProvider;
import com.oracle.bmc.http.client.HttpResponse;
import com.oracle.bmc.http.client.Method;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.annotation.Requires;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.inject.qualifiers.Qualifiers;
import io.micronaut.oraclecloud.core.ServiceOracleCloudClientConfigurationProperties;
import io.micronaut.runtime.server.EmbeddedServer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.TimeUnit;

class ManagedServiceSslTest {

    @Test
    void sslOptionForServiceKeepsTlsEnabled() throws Exception {
        try (ApplicationContext ctx = ApplicationContext.run(Map.of(
                 "spec.name", "ManagedServiceSslTest",
                 "micronaut.server.ssl.enabled", true,
                 "micronaut.server.ssl.build-self-signed", true,
                 "micronaut.server.ssl.port", -1,
                 "oci.clients.custom.ssl.insecure-trust-all-certificates", true));
             EmbeddedServer server = ctx.getBean(EmbeddedServer.class).start();
             HttpClient client = ctx.getBean(HttpProvider.class).newBuilder()
                 .property(NettyClientProperties.SERVICE_ID, "custom")
                 .baseUri(server.getURI())
                 .build();
             HttpResponse response = client.createRequest(Method.GET).appendPathPart("/service-ssl")
                 .execute().toCompletableFuture().get(30, TimeUnit.SECONDS)) {
            Assertions.assertEquals("true", response.textBody().toCompletableFuture().get(30, TimeUnit.SECONDS));
        }
    }

    @Test
    void sslCanBeDisabledExplicitlyForService() {
        try (ApplicationContext ctx = ApplicationContext.run(Map.of("oci.clients.custom.ssl.enabled", false))) {
            Assertions.assertFalse(ctx.getBean(ServiceOracleCloudClientConfigurationProperties.class, Qualifiers.byName("custom"))
                .getSslConfiguration().isEnabled());
        }
    }

    @Controller
    @Requires(property = "spec.name", value = "ManagedServiceSslTest")
    static class SslController {
        @Get("/service-ssl")
        String secure(io.micronaut.http.HttpRequest<?> request) {
            return String.valueOf(request.isSecure());
        }
    }
}
