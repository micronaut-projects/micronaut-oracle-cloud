package example

import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank

@Serdeable
case class Book(@NotBlank title: String, @Min(100) pages: Int)
