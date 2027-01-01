package example

import io.micronaut.http.client.annotation.Client

@Client("/os")
trait BucketClient extends BucketOperations
