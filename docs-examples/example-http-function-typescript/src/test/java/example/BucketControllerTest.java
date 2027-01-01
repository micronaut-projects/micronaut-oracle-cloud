package example;

import example.mock.MockData;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.oraclecloud.function.http.test.FnHttpTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Calls the TypeScript controller through the Fn testing harness, which starts the function, and with it
 * the application context of the controller, in a class loader of its own.
 */
class BucketControllerTest {

    @Test
    void listsBuckets() {
        MockData.bucketNames.add("b1");
        MockData.bucketNames.add("b2");

        HttpResponse<String> response = FnHttpTest.invoke(HttpRequest.GET("/os/buckets"), List.of(MockData.class));

        assertEquals(HttpStatus.OK, response.status());
        assertEquals("[\"b1\",\"b2\"]", response.body());
    }

    @AfterEach
    void cleanup() {
        MockData.reset();
    }
}
