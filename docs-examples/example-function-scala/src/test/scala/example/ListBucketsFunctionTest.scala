package example

import com.fnproject.fn.testing.FnTestingRule
import example.mock.MockData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ListBucketsFunctionTest:

  private val fn = FnTestingRule.createDefault()

  @Test
  def testFunction(): Unit =
    MockData.bucketNames.clear()
    MockData.bucketNames.add("b1")
    MockData.bucketNames.add("b2")

    fn.givenEvent().enqueue()
      .addSharedClass(MockData.getClass)
      .thenRun(classOf[ListBucketsFunction], "handleRequest")

    val body = fn.getOnlyResult.getBodyAsString
    assertEquals("""["b1","b2"]""", body)
