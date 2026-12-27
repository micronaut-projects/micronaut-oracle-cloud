package io.micronaut.oraclecloud.function.http;

import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MediaType;
import io.micronaut.oraclecloud.function.http.test.FnHttpTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FnHttpTestTest {

    @Test
    void theFunctionReadsTheRequestHeaders() {
        HttpResponse<String> response = FnHttpTest.invoke(
            HttpRequest.GET("/parameters/header").contentType(MediaType.TEXT_PLAIN_TYPE)
        );

        assertEquals(HttpStatus.OK, response.getStatus());
        assertEquals("Hello text/plain", response.body());
    }

    @Test
    void theResponseHasTheHeadersOfTheFunction() {
        HttpResponse<String> response = FnHttpTest.invoke(
            HttpRequest.POST("/parameters/fullRequest", "{\"name\":\"Fred\",\"age\":10}").contentType(MediaType.APPLICATION_JSON_TYPE)
        );

        assertEquals(HttpStatus.OK, response.getStatus());
        assertEquals("Bar", response.header("Foo"));
        assertEquals("{\"name\":\"Fred\",\"age\":10}", response.body());
    }
}
