package example

import com.oracle.bmc.ons.NotificationControlPlane
import com.oracle.bmc.ons.responses.PublishMessageResponse
import io.micronaut.context.annotation.Property
import io.micronaut.context.annotation.Replaces
import io.micronaut.context.annotation.Requires
import io.micronaut.http.HttpRequest
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.oraclecloud.notifications.NotificationDataPlaneFactory
import io.micronaut.oraclecloud.notifications.OracleCloudNotificationService
import io.micronaut.oraclecloud.notifications.OracleCloudNotificationsConfiguration
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import jakarta.inject.Singleton
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import reactor.core.scheduler.Schedulers
import java.util.concurrent.CopyOnWriteArrayList

@MicronautTest
@Property(name = "spec.name", value = "NotificationControllerTest")
class NotificationControllerTest {

    @Test
    fun publishesOutsideTheEventLoop(@Client("/") client: HttpClient, service: RecordingNotificationService) {
        val message = mapOf("title" to "Test title", "body" to "Test body")

        client.toBlocking().exchange<Any, Any>(HttpRequest.POST("/notifications", message))
        client.toBlocking().exchange<Any, Any>(HttpRequest.POST("/notifications/test-topic", message))

        assertEquals(
            listOf(
                Published(null, "Test title", "Test body", false),
                Published("test-topic", "Test title", "Test body", false)
            ), service.published
        )
    }
}

data class Published(val topicId: String?, val title: String, val body: String, val onEventLoop: Boolean)

@Singleton
@Replaces(OracleCloudNotificationService::class)
@Requires(property = "spec.name", value = "NotificationControllerTest")
open class RecordingNotificationService(
    controlPlane: NotificationControlPlane,
    dataPlaneFactory: NotificationDataPlaneFactory,
    configuration: OracleCloudNotificationsConfiguration
) : OracleCloudNotificationService(controlPlane, dataPlaneFactory, configuration) {

    val published = CopyOnWriteArrayList<Published>()

    override fun publish(title: String, body: String): PublishMessageResponse = record(null, title, body)

    override fun publish(topicId: String, title: String, body: String): PublishMessageResponse = record(topicId, title, body)

    private fun record(topicId: String?, title: String, body: String): PublishMessageResponse {
        published.add(Published(topicId, title, body, Schedulers.isInNonBlockingThread()))
        return PublishMessageResponse.builder().build()
    }
}
