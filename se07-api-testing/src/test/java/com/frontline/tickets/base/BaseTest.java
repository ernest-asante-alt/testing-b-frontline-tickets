package com.frontline.tickets.base;

import com.frontline.tickets.models.EventPayload;
import com.frontline.tickets.models.TicketTypePayload;
import com.frontline.tickets.specs.RequestSpecs;
import com.frontline.tickets.utils.TestDataReader;
import io.qameta.allure.Step;
import io.restassured.RestAssured;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static io.restassured.RestAssured.given;

/**
 * Base test class responsible for environment base-URI configuration,
 * shared RequestSpecification setup, isolated test data creation, and post-test cleanup.
 */
public abstract class BaseTest {

    private static final String DEFAULT_BASE_URL = "http://localhost:8080";
    protected static RequestSpecification jsonSpec;
    private final List<Long> createdEventIds = new ArrayList<>();

    @BeforeAll
    static void configureRestAssured() {
        String baseUrl = resolveBaseUrl();
        RestAssured.baseURI = baseUrl;
        RestAssured.enableLoggingOfRequestAndResponseIfValidationFails();
        jsonSpec = RequestSpecs.jsonRequestSpec(baseUrl);
    }

    @AfterEach
    void cleanupCreatedEvents() {
        for (Long eventId : createdEventIds) {
            given()
                    .spec(jsonSpec)
            .when()
                    .delete("/api/events/{id}", eventId)
            .then()
                    .statusCode(org.hamcrest.Matchers.anyOf(
                            org.hamcrest.Matchers.is(204),
                            org.hamcrest.Matchers.is(404)
                    ));
        }
        createdEventIds.clear();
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
        Properties devProps = TestDataReader.loadProperties("config/dev.properties");
        String configured = devProps.getProperty("api.baseUrl");
        return (configured != null && !configured.isBlank()) ? configured.trim() : DEFAULT_BASE_URL;
    }

    protected static String uniqueKey() {
        return UUID.randomUUID().toString();
    }

    protected void registerEventForCleanup(long eventId) {
        createdEventIds.add(eventId);
    }

    @Step("Create isolated test event: {name}")
    protected long createEvent(String name, String venue, String startsAt) {
        long eventId = given()
                .spec(jsonSpec)
                .body(new EventPayload(name, venue, startsAt))
        .when()
                .post("/api/events")
        .then()
                .log().ifValidationFails()
                .statusCode(201)
                .extract()
                .jsonPath()
                .getLong("id");
        createdEventIds.add(eventId);
        return eventId;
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
                .body(new TicketTypePayload(name, price, capacity))
        .when()
                .post("/api/events/{eventId}/ticket-types", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(201)
                .extract()
                .jsonPath()
                .getLong("id");
    }
}
