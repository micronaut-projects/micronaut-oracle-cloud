package example.mock

import scala.collection.mutable.ListBuffer

object MockData:

  val bucketNames: ListBuffer[String] = ListBuffer.empty
  val namespace = "test-namespace"
  val tenancyId = "test-tenancyId"
  val bucketLocation = "test-location"

  def reset(): Unit = bucketNames.clear()
