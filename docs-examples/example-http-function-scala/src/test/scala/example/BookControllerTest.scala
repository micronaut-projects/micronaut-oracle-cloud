package example

import io.micronaut.core.`type`.Argument
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import jakarta.inject.Inject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import reactor.core.publisher.Mono

import scala.compiletime.uninitialized

@MicronautTest
class BookControllerTest:

  @Inject
  @Client("/")
  var client: HttpClient = uninitialized

  @Test
  def testValidation(): Unit =
    val e = assertThrows(classOf[HttpClientResponseException], () =>
      Mono.from(client.exchange(HttpRequest.POST("/books", Book("", 400)), classOf[Book])).block()
    )

    assertEquals(HttpStatus.BAD_REQUEST, e.getStatus)

  @Test
  def testListBooks(): Unit =
    val created = Mono.from(client.exchange(HttpRequest.POST("/books", Book("Along Came a Spider", 400)), classOf[Book])).block()

    assertEquals(HttpStatus.CREATED, created.status)
    assertEquals(400, created.body.pages)

    val response = Mono.from(client.exchange(HttpRequest.GET[Any]("/books"), Argument.listOf(classOf[Book]))).block()

    assertEquals(HttpStatus.OK, response.status)
    assertEquals(2, response.body.size)
