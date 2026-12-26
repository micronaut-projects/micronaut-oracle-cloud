package example

// tag::imports[]
import com.oracle.bmc.objectstorage.ObjectStorage
import com.oracle.bmc.objectstorage.requests.GetNamespaceRequest
import com.oracle.bmc.objectstorage.requests.ListBucketsRequest
import io.micronaut.core.annotation.ReflectiveAccess
import io.micronaut.oraclecloud.core.TenancyIdProvider
import io.micronaut.oraclecloud.function.OciFunction
import jakarta.inject.Inject
import jakarta.inject.Singleton

import scala.compiletime.uninitialized
import scala.jdk.CollectionConverters.*
// end::imports[]

// tag::class[]
@Singleton
class ListBucketsFunction extends OciFunction: // <1>

  @Inject
  var objectStorage: ObjectStorage = uninitialized // <2>

  @Inject
  var tenantIdProvider: TenancyIdProvider = uninitialized
// end::class[]

  // tag::method[]
  @ReflectiveAccess
  def handleRequest(): List[String] =
    val getNamespaceRequest = GetNamespaceRequest.builder()
      .compartmentId(tenantIdProvider.getTenancyId)
      .build()
    val namespace = objectStorage.getNamespace(getNamespaceRequest).getValue

    val listBucketsRequest = ListBucketsRequest.builder()
      .namespaceName(namespace)
      .compartmentId(tenantIdProvider.getTenancyId)
      .build()

    // The paginator sends further requests until all pages are read
    objectStorage.getPaginators.listBucketsRecordIterator(listBucketsRequest)
      .asScala.map(_.getName).toList
  // end::method[]
