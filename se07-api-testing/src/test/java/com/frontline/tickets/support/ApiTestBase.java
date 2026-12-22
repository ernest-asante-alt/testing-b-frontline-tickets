package com.frontline.tickets.support;

import io.qameta.allure.Step;
import io.qameta.allure.restassured.AllureRestAssured;
import io.restassured.RestAssured;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.BeforeAll;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

/**
 * Shared REST Assured configuration, Allure HTTP attachment filter,
 * contract assertions, and isolated test-data helpers for Frontline Tickets API tests.
 */
public abstract class ApiTestBase {

    private static final String DEFAULT_BASE_URL = "http://localhost:8080";
    protected static RequestSpecification jsonSpec;

    @BeforeAll
    static void configureRestAssured() {
        String baseUrl = resolveBaseUrl();
        RestAssured.baseURI = baseUrl;

        jsonSpec = new RequestSpecBuilder()
                .setBaseUri(baseUrl)
                .setContentType(ContentType.JSON)
                .setAccept(ContentType.JSON)
                .addFilter(new AllureRestAssured())
                .build();
    }

    protected static String resolveBaseUrl() {
        String sysProp = System.getProperty("api.baseUrl");
        if (sysProp != null && !sysProp.isBlank()) {
            return sysProp.trim();
        }
        String envVar = System.getenv("API_BASE_URL");
        if (envVar != null && !envVar.isBlank()) {
            return envVar.trim();
        }
        return DEFAULT_BASE_URL;
    }

    protected static String uniqueKey() {
        return UUID.randomUUID().toString();
    }

    /**
     * Validates that an error payload conforms to the OpenAPI ApiError schema
     * without enforcing rigid field counts (forward-compatible).
     */
    protected static ValidatableResponse assertApiErrorContract(
            ValidatableResponse response,
            int expectedStatus,
            String expectedError) {
        return response
                .statusCode(expectedStatus)
                .contentType(ContentType.JSON)
                .body("timestamp", not(blankOrNullString()))
                .body("status", equalTo(expectedStatus))
                .body("error", equalTo(expectedError))
                .body("message", not(blankOrNullString()))
                .body("fields", notNullValue());
    }

    @Step("Create isolated test event: {name}")
    protected long createEvent(String name, String venue, String startsAt) {
        return given()
                .spec(jsonSpec)
                .body(Map.of(
                        "name", name,
                        "venue", venue,
                        "startsAt", startsAt
                ))
        .when()
                .post("/api/events")
        .then()
                .statusCode(201)
                .extract()
                .jsonPath()
                .getLong("id");
    }

    protected long createDefaultEvent() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return createEvent(
                "QA Event " + suffix,
                "Accra National Theatre",
                "2027-06-15T19:30:00"
        );
    }

    @Step("Create ticket type '{name}' for event {eventId} with capacity {capacity}")
    protected long createTicketType(long eventId, String name, BigDecimal price, int capacity) {
        return given()
                .spec(jsonSpec)
                .body(Map.of(
                        "name", name,
                        "price", price,
                        "capacity", capacity
                ))
        .when()
                .post("/api/events/{eventId}/ticket-types", eventId)
        .then()
                .statusCode(201)
                .extract()
                .jsonPath()
                .getLong("id");
    }
}
