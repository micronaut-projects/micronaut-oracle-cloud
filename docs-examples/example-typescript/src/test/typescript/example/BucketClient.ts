import { Delete, Get, Post } from "java:io.micronaut.http.annotation";
import { Client } from "java:io.micronaut.http.client.annotation";
import { provided } from "micronaut";

@Client("/os")
export abstract class BucketClient {

    @Get("/buckets")
    listBuckets(): Promise<string[]> {
        return provided();
    }

    @Post("/buckets/{name}")
    createBucket(name: string): Promise<string> {
        return provided();
    }

    @Delete("/buckets/{name}")
    deleteBucket(name: string): Promise<boolean> {
        return provided();
    }
}
