package com.frontline.tickets.specs;

import io.qameta.allure.restassured.AllureRestAssured;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.filter.log.LogDetail;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;

import static org.hamcrest.Matchers.blankOrNullString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;

/**
 * Reusable REST Assured RequestSpecification and shared OpenAPI contract assertions.
 */
public final class RequestSpecs {

    private RequestSpecs() {
    }

    public static RequestSpecification jsonRequestSpec(String baseUrl) {
        return new RequestSpecBuilder()
                .setBaseUri(baseUrl)
                .setContentType(ContentType.JSON)
                .setAccept(ContentType.JSON)
                .addFilter(new AllureRestAssured())
                .log(LogDetail.URI)
                .build();
    }

    /**
     * Validates that an error payload conforms to the OpenAPI ApiError schema
     * without enforcing rigid field counts (forward-compatible).
     */
    public static ValidatableResponse assertApiErrorContract(
            ValidatableResponse response,
            int expectedStatus,
            String expectedError) {
        return response
                .log().ifValidationFails()
                .statusCode(expectedStatus)
                .contentType(ContentType.JSON)
                .body("timestamp", not(blankOrNullString()))
                .body("status", equalTo(expectedStatus))
                .body("error", equalTo(expectedError))
                .body("message", not(blankOrNullString()))
                .body("fields", notNullValue());
    }
}
