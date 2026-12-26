package example

// tag::imports[]
import com.oracle.bmc.objectstorage.ObjectStorage
import com.oracle.bmc.objectstorage.model.CreateBucketDetails
import com.oracle.bmc.objectstorage.requests.CreateBucketRequest
import com.oracle.bmc.objectstorage.requests.DeleteBucketRequest
import com.oracle.bmc.objectstorage.requests.GetNamespaceRequest
import com.oracle.bmc.objectstorage.requests.ListBucketsRequest
import com.oracle.bmc.objectstorage.requests.ListObjectsRequest
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Delete
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.PathVariable
import io.micronaut.http.annotation.Post
import io.micronaut.http.annotation.QueryValue
import io.micronaut.oraclecloud.core.TenancyIdProvider
import org.jspecify.annotations.Nullable

import java.util.Optional
import scala.jdk.CollectionConverters.*
// end::imports[]

// tag::class[]
@Controller("/os")
class BucketController(objectStorage: ObjectStorage, tenancyIdProvider: TenancyIdProvider): // <1>
// end::class[]

  // tag::listBuckets[]
  @Get("/buckets{/compartmentId}")
  def listBuckets(@PathVariable @Nullable compartmentId: String): List[String] =
    val compartmentOcid = Option(compartmentId).getOrElse(tenancyIdProvider.getTenancyId)

    val getNamespaceRequest = GetNamespaceRequest.builder()
      .compartmentId(compartmentOcid)
      .build()
    val namespace = objectStorage.getNamespace(getNamespaceRequest).getValue

    val listBucketsRequest = ListBucketsRequest.builder()
      .namespaceName(namespace)
      .compartmentId(compartmentOcid)
      .build()

    // The paginator sends further requests until all pages are read
    objectStorage.getPaginators.listBucketsRecordIterator(listBucketsRequest)
      .asScala.map(_.getName).toList
  // end::listBuckets[]

  @Post(uri = "/echo/{name}", produces = Array(MediaType.TEXT_PLAIN))
  def testPost(@PathVariable name: String): String =
    println("/echo as POST")
    s"Hello, $name"

  @Get(uri = "/echo/{name}", produces = Array(MediaType.TEXT_PLAIN))
  def testGet(@PathVariable name: String): String =
    println("/echo as GET")
    s"Hello, $name"

  @Get("/objects/{bucketName}{/start}")
  def listObjects(
    @PathVariable bucketName: String,
    @PathVariable @Nullable start: String,
    @QueryValue limit: Optional[Integer]
  ): Map[String, Any] =
    val getNamespaceRequest = GetNamespaceRequest.builder()
      .compartmentId(tenancyIdProvider.getTenancyId)
      .build()
    val namespace = objectStorage.getNamespace(getNamespaceRequest).getValue

    val listObjectsRequest = ListObjectsRequest.builder()
      .bucketName(bucketName)
      .limit(limit.orElse(25))
      .namespaceName(namespace)
    Option(start).foreach(listObjectsRequest.start)

    val listObjects = objectStorage.listObjects(listObjectsRequest.build()).getListObjects
    Map(
      "nextStart" -> Option(listObjects.getNextStartWith).getOrElse(""),
      "objects" -> listObjects.getObjects.asScala.map(_.getName).toList
    )

  @Post("/buckets/{name}")
  def createBucket(@PathVariable name: String): String =
    val tenancyId = tenancyIdProvider.getTenancyId

    val getNamespaceRequest = GetNamespaceRequest.builder()
      .compartmentId(tenancyId)
      .build()
    val namespace = objectStorage.getNamespace(getNamespaceRequest).getValue

    val createBucketRequest = CreateBucketRequest.builder()
      .namespaceName(namespace)
      .createBucketDetails(CreateBucketDetails.builder()
        .compartmentId(tenancyId)
        .name(name)
        .build())
      .build()

    objectStorage.createBucket(createBucketRequest).getLocation

  @Delete("/buckets/{name}")
  def deleteBucket(@PathVariable name: String): Boolean =
    val getNamespaceRequest = GetNamespaceRequest.builder()
      .compartmentId(tenancyIdProvider.getTenancyId)
      .build()
    val namespace = objectStorage.getNamespace(getNamespaceRequest).getValue

    val deleteBucketRequest = DeleteBucketRequest.builder()
      .namespaceName(namespace)
      .bucketName(name)
      .build()

    objectStorage.deleteBucket(deleteBucketRequest)
    true
