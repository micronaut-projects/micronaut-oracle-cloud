package example.mock

import com.oracle.bmc.objectstorage.model.BucketSummary
import com.oracle.bmc.objectstorage.requests.CreateBucketRequest
import com.oracle.bmc.objectstorage.requests.DeleteBucketRequest
import com.oracle.bmc.objectstorage.requests.GetNamespaceRequest
import com.oracle.bmc.objectstorage.requests.ListBucketsRequest
import com.oracle.bmc.objectstorage.responses.CreateBucketResponse
import com.oracle.bmc.objectstorage.responses.DeleteBucketResponse
import com.oracle.bmc.objectstorage.responses.GetNamespaceResponse
import com.oracle.bmc.objectstorage.responses.ListBucketsResponse
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Replaces
import io.micronaut.oraclecloud.clients.reactor.objectstorage.ObjectStorageReactorClient
import jakarta.inject.Singleton
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.when
import reactor.core.publisher.Mono

import scala.jdk.CollectionConverters.*

@Factory
class MockObjectStorageFactory:

  @Singleton
  @Replaces(classOf[ObjectStorageReactorClient])
  def objectStorage(): ObjectStorageReactorClient =
    val objectStorage = mock(classOf[ObjectStorageReactorClient])

    when(objectStorage.getNamespace(any[GetNamespaceRequest]())).thenAnswer: _ =>
      Mono.just(GetNamespaceResponse.builder().value(MockData.namespace).build())

    when(objectStorage.createBucket(any[CreateBucketRequest]())).thenAnswer: invocation =>
      val request = invocation.getArgument[CreateBucketRequest](0)
      MockData.bucketNames += request.getCreateBucketDetails.getName
      Mono.just(CreateBucketResponse.builder().location(MockData.bucketLocation).build())

    when(objectStorage.listBuckets(any[ListBucketsRequest]())).thenAnswer: _ =>
      val bucketSummaries = MockData.bucketNames.map(name => BucketSummary.builder().name(name).build())
      Mono.just(ListBucketsResponse.builder().items(bucketSummaries.asJava).build())

    when(objectStorage.deleteBucket(any[DeleteBucketRequest]())).thenAnswer: invocation =>
      val request = invocation.getArgument[DeleteBucketRequest](0)
      MockData.bucketNames -= request.getBucketName
      Mono.just(DeleteBucketResponse.builder().build())

    objectStorage
