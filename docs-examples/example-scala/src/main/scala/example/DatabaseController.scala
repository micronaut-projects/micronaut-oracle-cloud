package example

import com.oracle.bmc.database.requests.ListAutonomousDatabasesRequest
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.PathVariable
import io.micronaut.oraclecloud.clients.reactor.database.DatabaseReactorClient
import io.micronaut.oraclecloud.core.TenancyIdProvider
import org.jspecify.annotations.Nullable
import reactor.core.publisher.Mono

import scala.jdk.CollectionConverters.*

@Controller("/db")
class DatabaseController(
  dbClient: DatabaseReactorClient,
  tenancyIdProvider: TenancyIdProvider
) extends DatabaseOperations:

  private val defaultCompartmentId = Option(System.getenv("COMPARTMENT_OCID"))

  @Get("/list{/compartmentId}")
  override def listDatabases(@PathVariable @Nullable compartmentId: String): Mono[List[String]] =
    val compartmentOcid = Option(compartmentId)
      .orElse(defaultCompartmentId)
      .getOrElse(tenancyIdProvider.getTenancyId)

    val listAutonomousDatabasesRequest = ListAutonomousDatabasesRequest.builder()
      .compartmentId(compartmentOcid)
      .build()
    dbClient.listAutonomousDatabases(listAutonomousDatabasesRequest)
      .map(_.getItems.asScala.map(_.getDbName).toList)
