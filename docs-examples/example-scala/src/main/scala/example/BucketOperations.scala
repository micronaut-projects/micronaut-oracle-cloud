package example

import io.micronaut.http.annotation.Delete
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Post
import org.jspecify.annotations.Nullable
import reactor.core.publisher.Mono

trait BucketOperations:

  @Get("/buckets{/compartmentId}")
  def listBuckets(@Nullable compartmentId: String): Mono[List[String]]

  @Post("/buckets/{name}")
  def createBucket(name: String): Mono[String]

  @Delete("/buckets/{name}")
  def deleteBucket(name: String): Mono[Boolean]
