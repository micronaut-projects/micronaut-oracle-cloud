package example

// tag::imports[]
import com.oracle.bmc.objectstorage.model.CreateBucketDetails
import com.oracle.bmc.objectstorage.requests.CreateBucketRequest
import com.oracle.bmc.objectstorage.requests.DeleteBucketRequest
import com.oracle.bmc.objectstorage.requests.GetNamespaceRequest
import com.oracle.bmc.objectstorage.requests.ListBucketsRequest
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Delete
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.PathVariable
import io.micronaut.http.annotation.Post
import io.micronaut.oraclecloud.clients.reactor.objectstorage.ObjectStorageReactorClient
import io.micronaut.oraclecloud.core.TenancyIdProvider
import org.jspecify.annotations.Nullable
import reactor.core.publisher.Mono

import scala.jdk.CollectionConverters.*
// end::imports[]

// tag::class[]
@Controller("/os")
class BucketController(
  objectStorage: ObjectStorageReactorClient,
  tenancyIdProvider: TenancyIdProvider // <1>
) extends BucketOperations:

  private val defaultCompartmentId = Option(System.getenv("COMPARTMENT_OCID"))
// end::class[]

  @Get("/buckets{/compartmentId}")
  override def listBuckets(@PathVariable @Nullable compartmentId: String): Mono[List[String]] =
    val compartmentOcid = Option(compartmentId)
      .orElse(defaultCompartmentId)
      .getOrElse(tenancyIdProvider.getTenancyId)

    val getNamespaceRequest = GetNamespaceRequest.builder()
      .compartmentId(compartmentOcid)
      .build()

    objectStorage.getNamespace(getNamespaceRequest).flatMap: namespaceResponse =>
      val listBucketsRequest = ListBucketsRequest.builder()
        .namespaceName(namespaceResponse.getValue)
        .compartmentId(compartmentOcid)
        .build()
      objectStorage.listBuckets(listBucketsRequest)
        .map(_.getItems.asScala.map(_.getName).toList)

  // tag::method[]
  @Post("/buckets/{name}")
  override def createBucket(name: String): Mono[String] =
    val compartmentId = defaultCompartmentId.getOrElse(tenancyIdProvider.getTenancyId)

    val getNamespaceRequest = GetNamespaceRequest.builder()
      .compartmentId(compartmentId)
      .build()
    objectStorage.getNamespace(getNamespaceRequest) // <1>
      .flatMap: namespaceResponse =>
        val createBucketRequest = CreateBucketRequest.builder()
          .namespaceName(namespaceResponse.getValue)
          .createBucketDetails(CreateBucketDetails.builder()
            .compartmentId(compartmentId)
            .name(name)
            .build())
          .build()

        objectStorage.createBucket(createBucketRequest) // <2>
          .map(_.getLocation) // <3>
  // end::method[]

  @Delete("/buckets/{name}")
  override def deleteBucket(name: String): Mono[Boolean] =
    val compartmentId = defaultCompartmentId.getOrElse(tenancyIdProvider.getTenancyId)

    val getNamespaceRequest = GetNamespaceRequest.builder()
      .compartmentId(compartmentId)
      .build()
    objectStorage.getNamespace(getNamespaceRequest).flatMap: namespaceResponse =>
      val deleteBucketRequest = DeleteBucketRequest.builder()
        .namespaceName(namespaceResponse.getValue)
        .bucketName(name)
        .build()

      objectStorage.deleteBucket(deleteBucketRequest).map(_ => true)
