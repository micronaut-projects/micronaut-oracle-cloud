package example.mock

import java.util

// The function runs in a class loader of its own, which has another copy of the Scala library. The data is shared with
// it, so it is held in Java collections.
object MockData:

  val bucketNames: util.List[String] = util.ArrayList()
  val objectNames: util.List[String] = util.ArrayList()
  val namespace = "test-namespace"
  val tenancyId = "test-tenancyId"
  val bucketLocation = "test-location"

  def reset(): Unit =
    bucketNames.clear()
    objectNames.clear()
