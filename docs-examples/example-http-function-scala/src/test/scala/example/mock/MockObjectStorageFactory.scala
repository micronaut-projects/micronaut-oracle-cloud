package example.mock

import com.oracle.bmc.auth.BasicAuthenticationDetailsProvider
import com.oracle.bmc.objectstorage.ObjectStorage
import com.oracle.bmc.objectstorage.ObjectStorageClient
import com.oracle.bmc.objectstorage.model.BucketSummary
import com.oracle.bmc.objectstorage.model.ListObjects
import com.oracle.bmc.objectstorage.model.ObjectSummary
import com.oracle.bmc.objectstorage.requests.CreateBucketRequest
import com.oracle.bmc.objectstorage.requests.DeleteBucketRequest
import com.oracle.bmc.objectstorage.requests.GetNamespaceRequest
import com.oracle.bmc.objectstorage.requests.ListBucketsRequest
import com.oracle.bmc.objectstorage.requests.ListObjectsRequest
import com.oracle.bmc.objectstorage.responses.CreateBucketResponse
import com.oracle.bmc.objectstorage.responses.DeleteBucketResponse
import com.oracle.bmc.objectstorage.responses.GetNamespaceResponse
import com.oracle.bmc.objectstorage.responses.ListBucketsResponse
import com.oracle.bmc.objectstorage.responses.ListObjectsResponse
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

      override def createBucket(request: CreateBucketRequest): CreateBucketResponse =
        MockData.bucketNames.add(request.getCreateBucketDetails.getName)
        CreateBucketResponse.builder()
          .location(MockData.bucketLocation)
          .build()

      override def listBuckets(request: ListBucketsRequest): ListBucketsResponse =
        // One bucket per page
        val page = Option(request.getPage).fold(0)(_.toInt)
        val bucketSummaries = MockData.bucketNames.asScala.slice(page, page + 1)
          .map(name => BucketSummary.builder().name(name).build())
        ListBucketsResponse.builder()
          .items(bucketSummaries.asJava)
          .opcNextPage(if page + 1 < MockData.bucketNames.size then (page + 1).toString else null)
          .build()

      override def listObjects(request: ListObjectsRequest): ListObjectsResponse =
        val objects = MockData.objectNames.asScala.map(name => ObjectSummary.builder().name(name).build())
        ListObjectsResponse.builder()
          .listObjects(ListObjects.builder().objects(objects.asJava).build())
          .build()

      override def deleteBucket(request: DeleteBucketRequest): DeleteBucketResponse =
        MockData.bucketNames.remove(request.getBucketName)
        DeleteBucketResponse.builder().build()
