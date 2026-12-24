package example

import io.micronaut.context.annotation.ConfigurationProperties

// tag::class[]
@ConfigurationProperties("my-secrets")
case class MySecretsConfig(
  one: String,
  two: String,
  three: Boolean,
  four: Int,
  five: Double
)
// end::class[]
