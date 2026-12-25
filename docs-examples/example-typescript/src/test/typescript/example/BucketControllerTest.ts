import { MockData } from "java:example.mock";
import { MicronautTest } from "java:io.micronaut.test.extensions.junit5.annotation";
import { Inject } from "java:jakarta.inject";
import { AfterEach, Assertions, Test } from "java:org.junit.jupiter.api";
import { BucketClient } from "./BucketClient";

// The OCI Object Storage client and the authentication are replaced by the Java mocks of src/test/java
@MicronautTest
export class BucketControllerTest {
    @Inject private readonly client!: BucketClient;

    @Test
    async listsBuckets(): Promise<void> {
        MockData.bucketNames.add("b1");
        MockData.bucketNames.add("b2");

        Assertions.assertEquals("b1,b2", (await this.client.listBuckets()).join());
    }

    @Test
    async createsAndDeletesABucket(): Promise<void> {
        Assertions.assertEquals("test-location", await this.client.createBucket("test-bucket"));
        Assertions.assertTrue(MockData.bucketNames.contains("test-bucket"));

        Assertions.assertTrue(await this.client.deleteBucket("test-bucket"));
        Assertions.assertFalse(MockData.bucketNames.contains("test-bucket"));
    }

    @AfterEach
    cleanup(): void {
        MockData.reset();
    }
}
