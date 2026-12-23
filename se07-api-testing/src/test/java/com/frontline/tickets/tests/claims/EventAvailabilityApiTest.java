package com.frontline.tickets.tests.claims;

import com.frontline.tickets.base.BaseTest;
import com.frontline.tickets.models.ClaimPayload;
import com.frontline.tickets.specs.RequestSpecs;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Severity;
import io.qameta.allure.SeverityLevel;
import io.qameta.allure.Story;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

@Epic("Frontline Tickets API")
@Feature("Live Event Availability (/api/events/{eventId}/availability)")
@Tag("availability")
class EventAvailabilityApiTest extends BaseTest {

    @Test
    @Tag("smoke")
    @Story("Initial availability totals")
    @Severity(SeverityLevel.NORMAL)
    @DisplayName("TC-AVL-001: Fresh event availability reports full remaining capacity and soldOut=false")
    void shouldReportInitialEventAvailabilityAccurately() {
        // Given an isolated event with two tiers (capacity 2 and 3)
        long eventId = createDefaultEvent();
        long tier1 = createTicketType(eventId, "Standard", new BigDecimal("100.00"), 2);
        long tier2 = createTicketType(eventId, "VIP", new BigDecimal("250.00"), 3);

        // When requesting availability
        // Then totals reflect 5 total capacity, 0 claimed, 5 remaining, soldOut=false
        given()
                .spec(jsonSpec)
        .when()
                .get("/api/events/{eventId}/availability", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .contentType(ContentType.JSON)
                .body("eventId", equalTo((int) eventId))
                .body("totalCapacity", equalTo(5))
                .body("totalClaimed", equalTo(0))
                .body("totalRemaining", equalTo(5))
                .body("soldOut", equalTo(false))
                .body("ticketTypes.find { it.ticketTypeId == " + tier1 + " }.remaining", equalTo(2))
                .body("ticketTypes.find { it.ticketTypeId == " + tier1 + " }.soldOut", equalTo(false))
                .body("ticketTypes.find { it.ticketTypeId == " + tier2 + " }.remaining", equalTo(3))
                .body("ticketTypes.find { it.ticketTypeId == " + tier2 + " }.soldOut", equalTo(false));
    }

    @Test
    @Story("Independent per-tier availability tracking")
    @Severity(SeverityLevel.CRITICAL)
    @DisplayName("TC-AVL-002: Selling out one tier leaves sibling tiers open and updates event totals")
    void shouldTrackTierAvailabilityIndependentlyWhenOneTierSellsOut() {
        // Given an event with Standard (capacity 1) and VIP (capacity 2)
        long eventId = createDefaultEvent();
        long standardId = createTicketType(eventId, "Standard", new BigDecimal("100.00"), 1);
        long vipId = createTicketType(eventId, "VIP", new BigDecimal("300.00"), 2);

        // When Standard sells out
        given()
                .spec(jsonSpec)
                .header("Idempotency-Key", uniqueKey())
                .body(new ClaimPayload(standardId, "Ama Mensah", "ama@example.com"))
        .when()
                .post("/api/events/{eventId}/claims", eventId)
        .then()
                .statusCode(201);

        // Then Standard is soldOut=true, VIP still has remaining=2, and event soldOut=false
        given()
                .spec(jsonSpec)
        .when()
                .get("/api/events/{eventId}/availability", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .body("totalCapacity", equalTo(3))
                .body("totalClaimed", equalTo(1))
                .body("totalRemaining", equalTo(2))
                .body("soldOut", equalTo(false))
                .body("ticketTypes.find { it.ticketTypeId == " + standardId + " }.soldOut", equalTo(true))
                .body("ticketTypes.find { it.ticketTypeId == " + standardId + " }.remaining", equalTo(0))
                .body("ticketTypes.find { it.ticketTypeId == " + vipId + " }.soldOut", equalTo(false))
                .body("ticketTypes.find { it.ticketTypeId == " + vipId + " }.remaining", equalTo(2));

        // And a buyer can still claim a VIP ticket
        given()
                .spec(jsonSpec)
                .header("Idempotency-Key", uniqueKey())
                .body(new ClaimPayload(vipId, "Kojo Boateng", "kojo@example.com"))
        .when()
                .post("/api/events/{eventId}/claims", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(201);
    }

    @Test
    @Tag("negative")
    @Story("Unknown event availability")
    @Severity(SeverityLevel.NORMAL)
    @DisplayName("TC-AVL-003: GET /availability for unknown event returns 404 ApiError")
    void shouldReturn404ForUnknownEventAvailability() {
        // Given an unknown event ID
        long unknownEventId = 777_777L;

        // When requesting availability -> Then 404 ApiError
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).when().get("/api/events/{eventId}/availability", unknownEventId).then(),
                404,
                "Not Found"
        );
    }
}
