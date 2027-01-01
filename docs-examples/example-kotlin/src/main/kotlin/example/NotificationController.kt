package example

// tag::imports[]
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.PathVariable
import io.micronaut.http.annotation.Post
import io.micronaut.oraclecloud.notifications.OracleCloudNotificationService
import io.micronaut.scheduling.TaskExecutors
import io.micronaut.scheduling.annotation.ExecuteOn
import io.micronaut.serde.annotation.Serdeable
// end::imports[]

// tag::class[]
@ExecuteOn(TaskExecutors.BLOCKING) // <1>
@Controller("/notifications")
class NotificationController(
    private val notificationService: OracleCloudNotificationService // <2>
) {
    @Post
    fun publish(@Body message: NotificationMessage) {
        notificationService.publish(message.title, message.body)
    }
// end::class[]

    // tag::explicit-topic[]
    @Post("/{topicId}")
    fun publish(@PathVariable topicId: String, @Body message: NotificationMessage) {
        notificationService.publish(topicId, message.title, message.body) // <1>
    }
    // end::explicit-topic[]

// tag::class[]
    @Serdeable
    data class NotificationMessage(val title: String, val body: String)
}
// end::class[]
