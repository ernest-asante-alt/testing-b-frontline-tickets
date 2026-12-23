package com.frontline.tickets.tests.tickettypes;

import com.fasterxml.jackson.databind.JsonNode;
import com.frontline.tickets.base.BaseTest;
import com.frontline.tickets.models.TicketTypePayload;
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

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static io.restassured.RestAssured.given;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;

@Epic("Frontline Tickets API")
@Feature("Ticket Types Management (/api/events/{eventId}/ticket-types)")
@Tag("ticket-types")
class TicketTypeApiTest extends BaseTest {

    private static final JsonNode TICKET_TYPES_DATA = TestDataReader.readJson("testdata/ticket-types.json");

    static Stream<Arguments> invalidTicketTypePayloads() {
        List<Arguments> args = new ArrayList<>();
        for (JsonNode entry : TICKET_TYPES_DATA.get("invalidTicketTypes")) {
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
    @Story("Ticket type full CRUD lifecycle")
    @Severity(SeverityLevel.CRITICAL)
    @DisplayName("TC-TT-001: Create, list, fetch, update, and delete ticket type for an event")
    void shouldCreateListGetUpdateAndDeleteTicketType() {
        // Given an isolated parent event and valid ticket type payloads
        long eventId = createDefaultEvent();
        TicketTypePayload initial = TestDataReader.toRecord(TICKET_TYPES_DATA.get("validTicketType"), TicketTypePayload.class);
        TicketTypePayload updated = TestDataReader.toRecord(TICKET_TYPES_DATA.get("updatedTicketType"), TicketTypePayload.class);

        // When creating the ticket type
        Response createResponse = given()
                .spec(jsonSpec)
                .body(initial)
        .when()
                .post("/api/events/{eventId}/ticket-types", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(201)
                .contentType(ContentType.JSON)
                .header("Location", matchesRegex(".*/api/events/" + eventId + "/ticket-types/\\d+$"))
                .body("id", notNullValue())
                .body("eventId", equalTo((int) eventId))
                .body("name", equalTo(initial.name()))
                .body("capacity", equalTo(initial.capacity()))
                .extract()
                .response();

        long ticketTypeId = createResponse.jsonPath().getLong("id");
        assertThat(createResponse.getHeader("Location"),
                endsWith("/api/events/" + eventId + "/ticket-types/" + ticketTypeId));
        assertThat(createResponse.jsonPath().getObject("price", BigDecimal.class), comparesEqualTo(initial.price()));

        // Then listing ticket types for the event contains the created ticket type
        given()
                .spec(jsonSpec)
        .when()
                .get("/api/events/{eventId}/ticket-types", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .body("id", hasItem((int) ticketTypeId))
                .body("find { it.id == " + ticketTypeId + " }.name", equalTo(initial.name()));

        // And fetching single ticket type returns it
        given()
                .spec(jsonSpec)
        .when()
                .get("/api/events/{eventId}/ticket-types/{id}", eventId, ticketTypeId)
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .body("id", equalTo((int) ticketTypeId))
                .body("eventId", equalTo((int) eventId));

        // When updating the ticket type
        Response updateResponse = given()
                .spec(jsonSpec)
                .body(updated)
        .when()
                .put("/api/events/{eventId}/ticket-types/{id}", eventId, ticketTypeId)
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .body("id", equalTo((int) ticketTypeId))
                .body("name", equalTo(updated.name()))
                .body("capacity", equalTo(updated.capacity()))
                .extract()
                .response();
        assertThat(updateResponse.jsonPath().getObject("price", BigDecimal.class), comparesEqualTo(updated.price()));

        // When deleting the ticket type
        given()
                .spec(jsonSpec)
        .when()
                .delete("/api/events/{eventId}/ticket-types/{id}", eventId, ticketTypeId)
        .then()
                .log().ifValidationFails()
                .statusCode(204);

        // Then subsequent GET returns 404 ApiError
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).when().get("/api/events/{eventId}/ticket-types/{id}", eventId, ticketTypeId).then(),
                404,
                "Not Found"
        );
    }

    @Test
    @Story("Boundary values for price and capacity")
    @Severity(SeverityLevel.NORMAL)
    @DisplayName("TC-TT-002: POST /ticket-types accepts zero price (0.00) and minimum capacity (1)")
    void shouldAcceptZeroPriceAndMinimumCapacityBoundary() {
        // Given an isolated event and a free ticket type with capacity 1
        long eventId = createDefaultEvent();
        TicketTypePayload freeBoundary = TestDataReader.toRecord(
                TICKET_TYPES_DATA.get("freeBoundaryTicketType"), TicketTypePayload.class);

        // When creating the ticket type
        Response response = given()
                .spec(jsonSpec)
                .body(freeBoundary)
        .when()
                .post("/api/events/{eventId}/ticket-types", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(201)
                .body("name", equalTo(freeBoundary.name()))
                .body("capacity", equalTo(1))
                .extract()
                .response();

        // Then price 0.00 is accepted
        assertThat(response.jsonPath().getObject("price", BigDecimal.class), comparesEqualTo(BigDecimal.ZERO));
    }

    @Test
    @Tag("negative")
    @Story("Cross-event ticket type isolation")
    @Severity(SeverityLevel.CRITICAL)
    @DisplayName("TC-TT-003: Accessing, updating, or deleting another event's ticket type returns 404")
    void shouldEnforceEventScopeIsolationWith404() {
        // Given two distinct events where ticketTypeId belongs only to eventA
        long eventA = createDefaultEvent();
        long eventB = createDefaultEvent();
        long ticketTypeId = createTicketType(eventA, "Event A Tier", new BigDecimal("80.00"), 10);
        TicketTypePayload updateBody = TestDataReader.toRecord(TICKET_TYPES_DATA.get("validTicketType"), TicketTypePayload.class);

        // When / Then GET under eventB fails with 404
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).when().get("/api/events/{eventId}/ticket-types/{id}", eventB, ticketTypeId).then(),
                404,
                "Not Found"
        );

        // When / Then PUT under eventB fails with 404
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).body(updateBody).when().put("/api/events/{eventId}/ticket-types/{id}", eventB, ticketTypeId).then(),
                404,
                "Not Found"
        );

        // When / Then DELETE under eventB fails with 404
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).when().delete("/api/events/{eventId}/ticket-types/{id}", eventB, ticketTypeId).then(),
                404,
                "Not Found"
        );
    }

    @ParameterizedTest(name = "TC-TT-004 [{index}]: {0}")
    @MethodSource("invalidTicketTypePayloads")
    @Tag("negative")
    @Story("Validation errors on ticket type creation")
    @Severity(SeverityLevel.NORMAL)
    @DisplayName("TC-TT-004: POST /ticket-types rejects invalid or boundary-violating payloads with 400")
    void shouldRejectInvalidTicketTypeWith400(String caseName, String rawJsonBody, List<String> expectedFields) {
        // Given an isolated event and invalid ticket type payload
        long eventId = createDefaultEvent();

        // When posting invalid ticket type data
        var response = given()
                .spec(jsonSpec)
                .body(rawJsonBody)
        .when()
                .post("/api/events/{eventId}/ticket-types", eventId)
        .then();

        // Then 400 ApiError contains expected field errors
        RequestSpecs.assertApiErrorContract(response, 400, "Bad Request")
                .body("message", equalTo("Invalid request"));
        for (String field : expectedFields) {
            response.body("fields." + field, not(blankOrNullString()));
        }
    }

    @Test
    @Tag("negative")
    @Story("Unknown parent event")
    @Severity(SeverityLevel.NORMAL)
    @DisplayName("TC-TT-005: Ticket type endpoints return 404 ApiError for unknown eventId")
    void shouldReturn404ForUnknownEventOnTicketTypeEndpoints() {
        // Given an unknown eventId
        long missingEventId = 888_888L;
        TicketTypePayload payload = TestDataReader.toRecord(TICKET_TYPES_DATA.get("validTicketType"), TicketTypePayload.class);

        // When / Then GET list returns 404
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).when().get("/api/events/{eventId}/ticket-types", missingEventId).then(),
                404,
                "Not Found"
        );

        // When / Then POST returns 404
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).body(payload).when().post("/api/events/{eventId}/ticket-types", missingEventId).then(),
                404,
                "Not Found"
        );

        // When / Then PUT returns 404
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).body(payload).when().put("/api/events/{eventId}/ticket-types/{id}", missingEventId, 1L).then(),
                404,
                "Not Found"
        );

        // When / Then DELETE returns 404
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).when().delete("/api/events/{eventId}/ticket-types/{id}", missingEventId, 1L).then(),
                404,
                "Not Found"
        );
    }
}
