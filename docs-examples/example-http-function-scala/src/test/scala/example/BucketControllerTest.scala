package example

import example.mock.MockData
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpStatus.OK
import io.micronaut.oraclecloud.function.http.test.FnHttpTest
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestMethodOrder

import java.util

@MicronautTest
@TestMethodOrder(classOf[MethodOrderer.OrderAnnotation])
// avoid running this test in parallel as the interactions with Object Storage
// can step on each other causing issues
class BucketControllerTest:

  private val testBucket = "__mn_oci_test_bucket"
  private val createDeleteUri = s"/os/buckets/$testBucket"
  private val sharedClasses: util.List[Class[?]] = util.List.of(MockData.getClass)

  @Test
  @Order(1)
  def testListBuckets(): Unit =
    MockData.bucketNames.add("b1")
    MockData.bucketNames.add("b2")

    val response = FnHttpTest.invoke(HttpRequest.GET[Any]("/os/buckets"), sharedClasses)

    assertEquals(OK, response.status)
    assertEquals("""["b1","b2"]""", response.body)

  @Test
  @Order(2)
  def testCreateBucket(): Unit =
    val response = FnHttpTest.invoke(HttpRequest.POST(createDeleteUri, ""), sharedClasses)

    assertEquals(OK, response.status)
    assertEquals(MockData.bucketLocation, response.body)

  @Test
  @Order(3)
  def testListObjects(): Unit =
    MockData.objectNames.add("o1")
    MockData.objectNames.add("o2")

    val response = FnHttpTest.invoke(HttpRequest.GET[Any](s"/os/objects/$testBucket"), sharedClasses)

    assertEquals(OK, response.status)
    assertTrue(response.body.contains(""""objects":["o1","o2"]"""))

  @Test
  @Order(4)
  def testDeleteBucket(): Unit =
    MockData.bucketNames.add("b1")
    MockData.bucketNames.add(testBucket)

    val response = FnHttpTest.invoke(HttpRequest.DELETE[Any](createDeleteUri), sharedClasses)

    assertEquals(OK, response.status)
    assertEquals("true", response.body)
    assertEquals(util.List.of("b1"), MockData.bucketNames)

  @AfterEach
  def cleanup(): Unit = MockData.reset()
