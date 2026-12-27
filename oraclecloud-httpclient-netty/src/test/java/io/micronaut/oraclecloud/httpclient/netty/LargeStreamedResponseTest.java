package io.micronaut.oraclecloud.httpclient.netty;

import com.oracle.bmc.http.client.HttpClient;
import com.oracle.bmc.http.client.HttpProvider;
import com.oracle.bmc.http.client.HttpResponse;
import com.oracle.bmc.http.client.Method;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.annotation.Requires;
import io.micronaut.http.MediaType;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.client.HttpClientConfiguration;
import io.micronaut.runtime.server.EmbeddedServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.InputStream;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

/**
 * {@link MicronautHttpResponse#streamBody()} splits the body between the returned stream and a
 * {@link LimitedBufferingSubscriber}, which cancels after the first few kilobytes. The rest of the
 * body must not be counted against the buffer limit of the client for the cancelled reader,
 * otherwise a stream longer than that limit fails however fast it is read.
 */
class LargeStreamedResponseTest {
    private static final int SIZE = HttpClientConfiguration.DEFAULT_MAX_CONTENT_LENGTH + 2 * 1024 * 1024;

    @Test
    @Timeout(60)
    void streamsResponseLargerThanTheDefaultBufferLimit() throws Exception {
        try (ApplicationContext ctx = ApplicationContext.run(Map.of(
            "spec.name", "LargeStreamedResponseTest",
            "micronaut.server.port", -1
        ));
             EmbeddedServer server = ctx.getBean(EmbeddedServer.class)) {
            server.start();

            try (HttpClient client = ctx.getBean(HttpProvider.class).newBuilder()
                .baseUri(server.getURI())
                .build();
                 HttpResponse response = client.createRequest(Method.GET)
                     .appendPathPart("/large")
                     .execute().toCompletableFuture()
                     .get(30, TimeUnit.SECONDS);
                 InputStream stream = response.streamBody().toCompletableFuture()
                     .get(30, TimeUnit.SECONDS)) {

                assertArrayEquals(content(), stream.readAllBytes());
            }
        }
    }

    private static byte[] content() {
        byte[] content = new byte[SIZE];
        new Random(1).nextBytes(content);
        return content;
    }

    @Controller("/large")
    @Requires(property = "spec.name", value = "LargeStreamedResponseTest")
    static class LargeController {
        @Get(produces = MediaType.APPLICATION_OCTET_STREAM)
        byte[] get() {
            return content();
        }
    }
}
