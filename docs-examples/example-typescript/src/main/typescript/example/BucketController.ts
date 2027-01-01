// tag::imports[]
import { CreateBucketDetails } from "java:com.oracle.bmc.objectstorage.model";
import { CreateBucketRequest, DeleteBucketRequest, GetNamespaceRequest, ListBucketsRequest } from "java:com.oracle.bmc.objectstorage.requests";
import { Controller, Delete, Get, PathVariable, Post } from "java:io.micronaut.http.annotation";
import { ObjectStorageReactorClient } from "java:io.micronaut.oraclecloud.clients.reactor.objectstorage";
import { TenancyIdProvider } from "java:io.micronaut.oraclecloud.core";
// end::imports[]

// tag::class[]
@Controller("/os")
export class BucketController {

    private readonly defaultCompartmentId = process.env.COMPARTMENT_OCID;

    constructor(private readonly objectStorage: ObjectStorageReactorClient,
                private readonly tenancyIdProvider: TenancyIdProvider) { // <1>
    }
// end::class[]

    @Get("/buckets{/compartmentId}")
    async listBuckets(@PathVariable compartmentId: string | null): Promise<string[]> {
        const compartmentOcid = compartmentId ?? this.defaultCompartmentId ?? this.tenancyIdProvider.getTenancyId()!;

        const namespaceResponse = (await this.objectStorage.getNamespace(GetNamespaceRequest.builder()
            .compartmentId(compartmentOcid).build()))!;

        const listBucketsResponse = (await this.objectStorage.listBuckets(ListBucketsRequest.builder()
            .namespaceName(namespaceResponse.getValue())
            .compartmentId(compartmentOcid)
            .build()))!;

        return [...listBucketsResponse.getItems()].map(bucket => bucket.getName());
    }

    // tag::method[]
    @Post("/buckets/{name}")
    async createBucket(name: string): Promise<string> {

        const compartmentId = this.defaultCompartmentId ?? this.tenancyIdProvider.getTenancyId()!;

        const getNamespaceRequest = GetNamespaceRequest.builder()
            .compartmentId(compartmentId).build();
        const namespaceResponse = (await this.objectStorage.getNamespace(getNamespaceRequest))!; // <1>

        const createBucketRequest = CreateBucketRequest.builder()
            .namespaceName(namespaceResponse.getValue())
            .createBucketDetails(CreateBucketDetails.builder()
                .compartmentId(compartmentId)
                .name(name)
                .build())
            .build();
        const createBucketResponse = (await this.objectStorage.createBucket(createBucketRequest))!; // <2>

        return createBucketResponse.getLocation(); // <3>
    }
    // end::method[]

    @Delete("/buckets/{name}")
    async deleteBucket(name: string): Promise<boolean> {
        const compartmentId = this.defaultCompartmentId ?? this.tenancyIdProvider.getTenancyId()!;

        const namespaceResponse = (await this.objectStorage.getNamespace(GetNamespaceRequest.builder()
            .compartmentId(compartmentId).build()))!;

        await this.objectStorage.deleteBucket(DeleteBucketRequest.builder()
            .namespaceName(namespaceResponse.getValue())
            .bucketName(name)
            .build());
        return true;
    }
// tag::class[]
}
// end::class[]
