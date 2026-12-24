package io.micronaut.oraclecloud.core;

import io.micronaut.context.ApplicationContext;
import io.micronaut.inject.qualifiers.Qualifiers;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class OracleCloudClientHttp2ConfigurationTest {

    @Test
    void defaultClient() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(
            "oci.client.http2.ping-interval-read", "8s",
            "oci.client.ws.compression.enabled", false
        ))) {
            assertHttp2(context.getBean(OracleCloudClientConfigurationProperties.class));
        }
    }

    @Test
    void serviceClient() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(
            "oci.clients.identity.http2.ping-interval-read", "8s",
            "oci.clients.identity.ws.compression.enabled", false
        ))) {
            assertHttp2(context.getBean(ServiceOracleCloudClientConfigurationProperties.class, Qualifiers.byName("identity")));
        }
    }

    @Test
    void http2SettingsDoNotBindUnderWebSocketCompression() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(
            "oci.client.ws.compression.ping-interval-read", "8s",
            "oci.clients.identity.ws.compression.ping-interval-read", "8s"
        ))) {
            assertNull(context.getBean(OracleCloudClientConfigurationProperties.class)
                .getHttp2Configuration().getPingIntervalRead());
            assertNull(context.getBean(ServiceOracleCloudClientConfigurationProperties.class, Qualifiers.byName("identity"))
                .getHttp2Configuration().getPingIntervalRead());
        }
    }

    private static void assertHttp2(AbstractOracleCloudClientConfigurationProperties configuration) {
        assertEquals(Duration.ofSeconds(8), configuration.getHttp2Configuration().getPingIntervalRead());
        assertFalse(configuration.getWebSocketCompressionConfiguration().isEnabled());
    }
}
