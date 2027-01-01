package example;

import com.oracle.bmc.ons.responses.PublishMessageResponse;
import io.micronaut.context.annotation.Property;
import io.micronaut.context.annotation.Replaces;
import io.micronaut.context.annotation.Requires;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.annotation.Client;
import io.micronaut.oraclecloud.notifications.OracleCloudNotificationService;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.Test;
import reactor.core.scheduler.Schedulers;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

@MicronautTest
@Requires(missingProperty = "micronaut.test.server.executable")
@Property(name = "spec.name", value = "NotificationControllerTest")
class NotificationControllerTest {

    @Test
    void publishesOutsideTheEventLoop(@Client("/") HttpClient client, RecordingNotificationService service) {
        Map<String, String> message = Map.of("title", "Test title", "body", "Test body");

        client.toBlocking().exchange(HttpRequest.POST("/notifications", message));
        client.toBlocking().exchange(HttpRequest.POST("/notifications/test-topic", message));

        assertEquals(List.of(
            new Published(null, "Test title", "Test body", false),
            new Published("test-topic", "Test title", "Test body", false)
        ), service.published);
    }

    record Published(String topicId, String title, String body, boolean onEventLoop) {
    }

    @Singleton
    @Replaces(OracleCloudNotificationService.class)
    @Requires(property = "spec.name", value = "NotificationControllerTest")
    static class RecordingNotificationService extends OracleCloudNotificationService {
        final List<Published> published = new CopyOnWriteArrayList<>();

        @Inject
        RecordingNotificationService() {
            super(null, null, null);
        }

        @Override
        public PublishMessageResponse publish(String title, String body) {
            return publish(null, title, body);
        }

        @Override
        public PublishMessageResponse publish(String topicId, String title, String body) {
            published.add(new Published(topicId, title, body, Schedulers.isInNonBlockingThread()));
            return PublishMessageResponse.builder().build();
        }
    }
}
