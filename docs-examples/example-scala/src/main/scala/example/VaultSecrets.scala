package example

import io.micronaut.context.annotation.Property
import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

import scala.compiletime.uninitialized

@Singleton
class VaultSecrets:

  // tag::value[]
  @Value("${SECRET_ONE}") var secretOne: String = uninitialized
  // end::value[]

  // tag::property[]
  @Property(name = "SECRET_TWO") var secretTwo: String = uninitialized
  // end::property[]
