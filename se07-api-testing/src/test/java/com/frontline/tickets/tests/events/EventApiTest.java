package com.frontline.tickets.tests.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.frontline.tickets.base.BaseTest;
import com.frontline.tickets.models.EventPayload;
import com.frontline.tickets.specs.RequestSpecs;
import com.frontline.tickets.utils.TestDataReader;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Severity;
import io.qameta.allure.SeverityLevel;
import io.qameta.allure.Story;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static io.restassured.RestAssured.given;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;

@Epic("Frontline Tickets API")
@Feature("Events Management (/api/events)")
@Tag("events")
class EventApiTest extends BaseTest {

    private static final JsonNode EVENTS_DATA = TestDataReader.readJson("testdata/events.json");

    static Stream<Arguments> invalidEventPayloads() {
        List<Arguments> args = new ArrayList<>();
        for (JsonNode entry : EVENTS_DATA.get("invalidEvents")) {
            List<String> fields = new ArrayList<>();
            entry.get("expectedFields").forEach(f -> fields.add(f.asText()));
            args.add(Arguments.of(
                    entry.get("caseName").asText(),
                    TestDataReader.toJsonString(entry.get("payload")),
                    fields
            ));
        }
        return args.stream();
    }

    @Test
    @Tag("smoke")
    @Story("List events")
    @Severity(SeverityLevel.NORMAL)
    @DisplayName("TC-EVT-001: GET /api/events returns 200 and event contract fields")
    void shouldListEvents() {
        // Given an isolated event exists in the system
        EventPayload payload = TestDataReader.toRecord(EVENTS_DATA.get("validEvent"), EventPayload.class);
        long createdId = createEvent(payload.name(), payload.venue(), payload.startsAt());

        // When listing all events
        Response response = given()
                .spec(jsonSpec)
        .when()
                .get("/api/events")
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .contentType(ContentType.JSON)
                .body("size()", greaterThanOrEqualTo(1))
                .body("id", hasItem((int) createdId))
                .extract()
                .response();

        // Then every returned event exposes the core OpenAPI contract fields
        assertThat(response.jsonPath().getString("find { it.id == " + createdId + " }.name"), equalTo(payload.name()));
        assertThat(response.jsonPath().getString("find { it.id == " + createdId + " }.venue"), equalTo(payload.venue()));
        assertThat(response.jsonPath().getString("find { it.id == " + createdId + " }.startsAt"), equalTo(payload.startsAt()));
    }

    @Test
    @Tag("smoke")
    @Story("Create and fetch event")
    @Severity(SeverityLevel.CRITICAL)
    @DisplayName("TC-EVT-002: POST /api/events returns 201 with Location header and GET fetches it")
    void shouldCreateAndFetchEvent() {
        // Given a valid event payload from test data
        EventPayload payload = TestDataReader.toRecord(EVENTS_DATA.get("validEvent"), EventPayload.class);

        // When creating the event
        Response createResponse = given()
                .spec(jsonSpec)
                .body(payload)
        .when()
                .post("/api/events")
        .then()
                .log().ifValidationFails()
                .statusCode(201)
                .contentType(ContentType.JSON)
                .header("Location", matchesRegex(".*/api/events/\\d+$"))
                .body("id", notNullValue())
                .body("name", equalTo(payload.name()))
                .body("venue", equalTo(payload.venue()))
                .body("startsAt", equalTo(payload.startsAt()))
                .extract()
                .response();

        long eventId = createResponse.jsonPath().getLong("id");
        registerEventForCleanup(eventId);
        assertThat(createResponse.getHeader("Location"), endsWith("/api/events/" + eventId));

        // Then fetching by ID returns the same persisted event
        given()
                .spec(jsonSpec)
        .when()
                .get("/api/events/{id}", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .contentType(ContentType.JSON)
                .body("id", equalTo((int) eventId))
                .body("name", equalTo(payload.name()))
                .body("venue", equalTo(payload.venue()))
                .body("startsAt", equalTo(payload.startsAt()));
    }

    @Test
    @Story("Update event")
    @Severity(SeverityLevel.NORMAL)
    @DisplayName("TC-EVT-003: PUT /api/events/{id} updates event details and persists changes")
    void shouldUpdateEvent() {
        // Given an existing event
        EventPayload initial = TestDataReader.toRecord(EVENTS_DATA.get("validEvent"), EventPayload.class);
        EventPayload updated = TestDataReader.toRecord(EVENTS_DATA.get("updatedEvent"), EventPayload.class);
        long eventId = createEvent(initial.name(), initial.venue(), initial.startsAt());

        // When updating the event via PUT
        given()
                .spec(jsonSpec)
                .body(updated)
        .when()
                .put("/api/events/{id}", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .contentType(ContentType.JSON)
                .body("id", equalTo((int) eventId))
                .body("name", equalTo(updated.name()))
                .body("venue", equalTo(updated.venue()))
                .body("startsAt", equalTo(updated.startsAt()));

        // Then subsequent GET reflects the updated state
        given()
                .spec(jsonSpec)
        .when()
                .get("/api/events/{id}", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .body("name", equalTo(updated.name()))
                .body("venue", equalTo(updated.venue()));
    }

    @Test
    @Story("Delete event")
    @Severity(SeverityLevel.NORMAL)
    @DisplayName("TC-EVT-004: DELETE /api/events/{id} returns 204 and subsequent GET returns 404")
    void shouldDeleteEvent() {
        // Given an existing event
        long eventId = createDefaultEvent();

        // When deleting the event
        given()
                .spec(jsonSpec)
        .when()
                .delete("/api/events/{id}", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(204);

        // Then fetching the deleted event returns 404 ApiError
        RequestSpecs.assertApiErrorContract(
                given()
                        .spec(jsonSpec)
                .when()
                        .get("/api/events/{id}", eventId)
                .then(),
                404,
                "Not Found"
        );
    }

    @ParameterizedTest(name = "TC-EVT-005 [{index}]: {0}")
    @MethodSource("invalidEventPayloads")
    @Tag("negative")
    @Story("Validation errors on event creation")
    @Severity(SeverityLevel.NORMAL)
    @DisplayName("TC-EVT-005: POST /api/events rejects invalid payloads with 400 ApiError")
    void shouldRejectInvalidEventPayloadWith400(String caseName, String rawJsonBody, List<String> expectedFields) {
        // Given an invalid event request payload

        // When posting to /api/events
        var response = given()
                .spec(jsonSpec)
                .body(rawJsonBody)
        .when()
                .post("/api/events")
        .then();

        // Then 400 ApiError is returned with field-level details
        RequestSpecs.assertApiErrorContract(response, 400, "Bad Request")
                .body("message", equalTo("Invalid request"));
        for (String field : expectedFields) {
            response.body("fields." + field, not(blankOrNullString()));
        }
    }

    @Test
    @Tag("negative")
    @Story("Malformed JSON handling")
    @Severity(SeverityLevel.MINOR)
    @DisplayName("TC-EVT-006: POST /api/events rejects malformed JSON with 400 ApiError")
    void shouldRejectMalformedJsonWith400() {
        // Given a syntactically invalid JSON payload
        String malformedJson = "{\"name\": \"Broken Event\", \"startsAt\": ";

        // When posting to /api/events
        var response = given()
                .spec(jsonSpec)
                .body(malformedJson)
        .when()
                .post("/api/events")
        .then();

        // Then 400 ApiError reports malformed JSON
        RequestSpecs.assertApiErrorContract(response, 400, "Bad Request")
                .body("message", equalTo("Malformed JSON request"));
    }

    @Test
    @Tag("negative")
    @Story("Missing event handling")
    @Severity(SeverityLevel.NORMAL)
    @DisplayName("TC-EVT-007: GET, PUT, and DELETE on unknown event ID return 404 ApiError")
    void shouldReturn404ForMissingEventOnGetPutDelete() {
        // Given a non-existent event ID and valid update body
        long missingEventId = 999_999L;
        EventPayload payload = TestDataReader.toRecord(EVENTS_DATA.get("validEvent"), EventPayload.class);

        // When / Then GET returns 404
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).when().get("/api/events/{id}", missingEventId).then(),
                404,
                "Not Found"
        );

        // When / Then PUT returns 404
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).body(payload).when().put("/api/events/{id}", missingEventId).then(),
                404,
                "Not Found"
        );

        // When / Then DELETE returns 404
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).when().delete("/api/events/{id}", missingEventId).then(),
                404,
                "Not Found"
        );
    }

    @Test
    @Tag("negative")
    @Story("Path parameter type mismatch")
    @Severity(SeverityLevel.MINOR)
    @DisplayName("TC-EVT-008: GET /api/events/{id} with non-numeric ID returns 400 ApiError")
    void shouldReturn400ForNonNumericEventId() {
        // Given a non-numeric event path parameter
        String invalidId = "not-a-number";

        // When requesting the event
        var response = given()
                .spec(jsonSpec)
        .when()
                .get("/api/events/{id}", invalidId)
        .then();

        // Then 400 ApiError reports the invalid id parameter
        RequestSpecs.assertApiErrorContract(response, 400, "Bad Request")
                .body("fields.id", not(blankOrNullString()));
    }
}
