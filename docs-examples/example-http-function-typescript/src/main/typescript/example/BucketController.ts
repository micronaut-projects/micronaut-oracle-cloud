// tag::imports[]
import { ObjectStorage } from "java:com.oracle.bmc.objectstorage";
import { GetNamespaceRequest, ListBucketsRequest } from "java:com.oracle.bmc.objectstorage.requests";
import { Controller, Get, PathVariable } from "java:io.micronaut.http.annotation";
import { TenancyIdProvider } from "java:io.micronaut.oraclecloud.core";
import { TaskExecutors } from "java:io.micronaut.scheduling";
import { ExecuteOn } from "java:io.micronaut.scheduling.annotation";
// end::imports[]

// tag::class[]
@Controller("/os")
@ExecuteOn(TaskExecutors.BLOCKING)
export class BucketController {

    constructor(private readonly objectStorage: ObjectStorage,
                private readonly tenancyIdProvider: TenancyIdProvider) { // <1>
    }
// end::class[]

    // tag::listBuckets[]
    @Get("/buckets{/compartmentId}")
    listBuckets(@PathVariable compartmentId: string | null): string[] {

        const compartmentOcid = compartmentId ?? this.tenancyIdProvider.getTenancyId()!;

        const getNamespaceRequest = GetNamespaceRequest.builder()
            .compartmentId(compartmentOcid).build();
        const namespace = this.objectStorage.getNamespace(getNamespaceRequest).getValue();

        const listBucketsRequest = ListBucketsRequest.builder()
            .namespaceName(namespace)
            .compartmentId(compartmentOcid)
            .build();

        return [...this.objectStorage.listBuckets(listBucketsRequest).getItems()]
            .map(bucket => bucket.getName());
    }
    // end::listBuckets[]
// tag::class[]
}
// end::class[]
