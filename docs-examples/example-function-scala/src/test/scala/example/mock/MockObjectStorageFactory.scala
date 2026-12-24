package example.mock

import com.oracle.bmc.auth.BasicAuthenticationDetailsProvider
import com.oracle.bmc.objectstorage.ObjectStorage
import com.oracle.bmc.objectstorage.ObjectStorageClient
import com.oracle.bmc.objectstorage.model.BucketSummary
import com.oracle.bmc.objectstorage.requests.GetNamespaceRequest
import com.oracle.bmc.objectstorage.requests.ListBucketsRequest
import com.oracle.bmc.objectstorage.responses.GetNamespaceResponse
import com.oracle.bmc.objectstorage.responses.ListBucketsResponse
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Replaces
import jakarta.inject.Singleton

import scala.jdk.CollectionConverters.*

@Factory
class MockObjectStorageFactory:

  @Singleton
  @Replaces(classOf[ObjectStorageClient])
  def objectStorage(authDetailsProvider: BasicAuthenticationDetailsProvider): ObjectStorage =
    new ObjectStorageClient(authDetailsProvider):

      override def getNamespace(request: GetNamespaceRequest): GetNamespaceResponse =
        GetNamespaceResponse.builder().value(MockData.namespace).build()

      override def listBuckets(request: ListBucketsRequest): ListBucketsResponse =
        val bucketSummaries = MockData.bucketNames.asScala.map(name => BucketSummary.builder().name(name).build())
        ListBucketsResponse.builder()
          .items(bucketSummaries.asJava)
          .build()
