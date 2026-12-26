package example

import example.mock.MockData
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import jakarta.inject.Inject
import org.apache.commons.lang3.RandomStringUtils
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

import scala.compiletime.uninitialized

@MicronautTest
class BucketControllerTest:

  @Inject
  var client: BucketClient = uninitialized

  @Test
  def testBuckets(): Unit =
    MockData.bucketNames ++= Seq("b1", "b2")

    val bucketName = s"test-bucket-${RandomStringUtils.randomAlphanumeric(10)}"

    val names = client.listBuckets(null).block()
    assertEquals(List("b1", "b2"), names)

    val location = client.createBucket(bucketName).block()
    assertNotNull(location)
    assertEquals(List("b1", "b2", bucketName), MockData.bucketNames.toList)

    val result = client.deleteBucket(bucketName).block()
    assertTrue(result)
    assertEquals(List("b1", "b2"), MockData.bucketNames.toList)

  @AfterEach
  def cleanup(): Unit = MockData.reset()
