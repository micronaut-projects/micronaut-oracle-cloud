package example

import io.micronaut.http.HttpResponse
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Delete
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Post
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull

import java.util.Optional
import scala.collection.concurrent.TrieMap
import scala.jdk.OptionConverters.*

@Controller("/books")
class BookController:

  private val books = TrieMap(
    "The Stand" -> Book("The Stand", 1000),
    "The Shining" -> Book("The Shining", 400)
  )

  @Get("/")
  def list(): List[Book] = books.values.toList

  @Post("/")
  def save(@Valid @NotNull @Body book: Book): HttpResponse[Book] =
    books.put(book.title, book)
    HttpResponse.created(book)

  @Delete("/{title}")
  def delete(@NotBlank title: String): Optional[Book] = books.remove(title).toJava
