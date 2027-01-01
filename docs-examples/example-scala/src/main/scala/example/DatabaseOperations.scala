package example

import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.PathVariable
import org.jspecify.annotations.Nullable
import org.reactivestreams.Publisher

trait DatabaseOperations:

  @Get("/list{/compartmentId}")
  def listDatabases(@PathVariable @Nullable compartmentId: String): Publisher[List[String]]
