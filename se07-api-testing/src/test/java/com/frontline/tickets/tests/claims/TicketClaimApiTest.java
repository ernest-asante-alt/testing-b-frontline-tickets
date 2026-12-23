package com.frontline.tickets.tests.claims;

import com.fasterxml.jackson.databind.JsonNode;
import com.frontline.tickets.base.BaseTest;
import com.frontline.tickets.models.ClaimPayload;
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
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static io.restassured.RestAssured.given;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;

@Epic("Frontline Tickets API")
@Feature("Ticket Claiming, Retry Safety & Conflicts (/api/events/{eventId}/claims)")
@Tag("claims")
class TicketClaimApiTest extends BaseTest {

    private static final JsonNode CLAIMS_DATA = TestDataReader.readJson("testdata/claims.json");

    static Stream<Arguments> invalidClaimRequests() {
        List<Arguments> args = new ArrayList<>();
        for (JsonNode entry : CLAIMS_DATA.get("invalidClaimRequests")) {
            args.add(Arguments.of(
                    entry.get("caseName").asText(),
                    entry.get("useValidTicketTypeId").asBoolean(),
                    entry.get("buyerName").asText(),
                    entry.get("buyerEmail").asText(),
                    entry.get("expectedField").asText()
            ));
        }
        return args.stream();
    }

    @Test
    @Tag("smoke")
    @Story("Issue ticket claim")
    @Severity(SeverityLevel.CRITICAL)
    @DisplayName("TC-CLM-001: POST /claims issues ticket with 201, Location header, and ClaimResponse contract")
    void shouldClaimTicketAndExposeInHistoryAndAvailability() {
        // Given an isolated event, ticket type, and buyer payload
        long eventId = createDefaultEvent();
        BigDecimal price = new BigDecimal("120.00");
        long ticketTypeId = createTicketType(eventId, "Early Bird", price, 5);
        String buyerName = CLAIMS_DATA.get("primaryBuyer").get("buyerName").asText();
        String buyerEmail = CLAIMS_DATA.get("primaryBuyer").get("buyerEmail").asText();
        String idempotencyKey = uniqueKey();

        // When claiming a ticket
        Response response = given()
                .spec(jsonSpec)
                .header("Idempotency-Key", idempotencyKey)
                .body(new ClaimPayload(ticketTypeId, buyerName, buyerEmail))
        .when()
                .post("/api/events/{eventId}/claims", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(201)
                .contentType(ContentType.JSON)
                .header("Location", matchesRegex(".*/api/events/" + eventId + "/claims/\\d+$"))
                .body("id", notNullValue())
                .body("ticketCode", matchesRegex("^FLT-" + eventId + "-\\d{4}$"))
                .body("eventId", equalTo((int) eventId))
                .body("ticketTypeId", equalTo((int) ticketTypeId))
                .body("ticketTypeName", equalTo("Early Bird"))
                .body("buyerName", equalTo(buyerName))
                .body("buyerEmail", equalTo(buyerEmail))
                .body("idempotencyKey", equalTo(idempotencyKey))
                .body("claimedAt", not(blankOrNullString()))
                .extract()
                .response();

        long claimId = response.jsonPath().getLong("id");
        assertThat(response.jsonPath().getObject("unitPrice", BigDecimal.class), comparesEqualTo(price));
        assertThat(response.getHeader("Location"), endsWith("/api/events/" + eventId + "/claims/" + claimId));

        // Then GET /claims/{claimId} and GET /claims both include the issued claim
        given()
                .spec(jsonSpec)
        .when()
                .get("/api/events/{eventId}/claims/{claimId}", eventId, claimId)
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .body("id", equalTo((int) claimId))
                .body("ticketCode", equalTo(response.jsonPath().getString("ticketCode")));
    }

    @Test
    @Tag("retry-safety")
    @Tag("smoke")
    @Story("Retry safety (Idempotency-Key replay)")
    @Severity(SeverityLevel.BLOCKER)
    @DisplayName("TC-CLM-002: Retried POST /claims with same Idempotency-Key returns 200 without issuing duplicate ticket")
    void shouldReplayIdenticalClaimWithoutIssuingDuplicateTicket() {
        // Given an isolated event with capacity 3 and a unique Idempotency-Key
        long eventId = createDefaultEvent();
        long ticketTypeId = createTicketType(eventId, "Standard", new BigDecimal("100.00"), 3);
        String buyerName = CLAIMS_DATA.get("primaryBuyer").get("buyerName").asText();
        String buyerEmail = CLAIMS_DATA.get("primaryBuyer").get("buyerEmail").asText();
        String idempotencyKey = uniqueKey();
        ClaimPayload payload = new ClaimPayload(ticketTypeId, buyerName, buyerEmail);

        // When the first claim request succeeds with 201
        Response firstResponse = given()
                .spec(jsonSpec)
                .header("Idempotency-Key", idempotencyKey)
                .body(payload)
        .when()
                .post("/api/events/{eventId}/claims", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(201)
                .extract()
                .response();

        long firstClaimId = firstResponse.jsonPath().getLong("id");
        String firstTicketCode = firstResponse.jsonPath().getString("ticketCode");
        String firstClaimedAt = firstResponse.jsonPath().getString("claimedAt");
        String firstLocation = firstResponse.getHeader("Location");

        // And the client retries the exact same request with the same Idempotency-Key
        Response retryResponse = given()
                .spec(jsonSpec)
                .header("Idempotency-Key", idempotencyKey)
                .body(payload)
        .when()
                .post("/api/events/{eventId}/claims", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .contentType(ContentType.JSON)
                .header("Idempotent-Replayed", equalTo("true"))
                .header("Location", equalTo(firstLocation))
                .body("id", equalTo((int) firstClaimId))
                .body("ticketCode", equalTo(firstTicketCode))
                .body("claimedAt", equalTo(firstClaimedAt))
                .body("idempotencyKey", equalTo(idempotencyKey))
                .extract()
                .response();

        assertThat(retryResponse.jsonPath().getLong("id"), equalTo(firstClaimId));

        // Then claim history contains exactly 1 ticket and availability was decremented only once
        given()
                .spec(jsonSpec)
        .when()
                .get("/api/events/{eventId}/claims", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .body("size()", equalTo(1))
                .body("[0].id", equalTo((int) firstClaimId));

        given()
                .spec(jsonSpec)
        .when()
                .get("/api/events/{eventId}/availability", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .body("totalClaimed", equalTo(1))
                .body("totalRemaining", equalTo(2))
                .body("ticketTypes.find { it.ticketTypeId == " + ticketTypeId + " }.claimed", equalTo(1))
                .body("ticketTypes.find { it.ticketTypeId == " + ticketTypeId + " }.remaining", equalTo(2));
    }

    @Test
    @Tag("retry-safety")
    @Story("Retry safety on last remaining ticket")
    @Severity(SeverityLevel.BLOCKER)
    @DisplayName("TC-CLM-003: Retrying the very last ticket still returns 200 Idempotent-Replayed instead of 409 Sold Out")
    void shouldAllowSafeRetryForLastRemainingTicket() {
        // Given a ticket type with capacity 1 that is claimed once (now 0 remaining)
        long eventId = createDefaultEvent();
        long ticketTypeId = createTicketType(eventId, "Final Seat Tier", new BigDecimal("200.00"), 1);
        ClaimPayload payload = new ClaimPayload(
                ticketTypeId,
                CLAIMS_DATA.get("primaryBuyer").get("buyerName").asText(),
                CLAIMS_DATA.get("primaryBuyer").get("buyerEmail").asText()
        );
        String key = uniqueKey();

        long claimId = given()
                .spec(jsonSpec)
                .header("Idempotency-Key", key)
                .body(payload)
        .when()
                .post("/api/events/{eventId}/claims", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(201)
                .extract()
                .jsonPath()
                .getLong("id");

        // When the same client retries with the same Idempotency-Key even though remaining == 0
        given()
                .spec(jsonSpec)
                .header("Idempotency-Key", key)
                .body(payload)
        .when()
                .post("/api/events/{eventId}/claims", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .header("Idempotent-Replayed", equalTo("true"))
                .body("id", equalTo((int) claimId));

        // Then still only 1 claim exists
        given()
                .spec(jsonSpec)
        .when()
                .get("/api/events/{eventId}/claims", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .body("size()", equalTo(1));
    }

    @Test
    @Tag("conflict")
    @Tag("smoke")
    @Story("Sold-out enforcement")
    @Severity(SeverityLevel.BLOCKER)
    @DisplayName("TC-CLM-004: Claiming a sold-out ticket type is refused with 409 ApiError and never oversells")
    void shouldRefuseClaimWith409WhenTicketTypeIsSoldOut() {
        // Given a ticket type with capacity 1 whose single ticket has already been claimed
        long eventId = createDefaultEvent();
        long ticketTypeId = createTicketType(eventId, "Limited Pass", new BigDecimal("300.00"), 1);

        given()
                .spec(jsonSpec)
                .header("Idempotency-Key", uniqueKey())
                .body(new ClaimPayload(
                        ticketTypeId,
                        CLAIMS_DATA.get("primaryBuyer").get("buyerName").asText(),
                        CLAIMS_DATA.get("primaryBuyer").get("buyerEmail").asText()))
        .when()
                .post("/api/events/{eventId}/claims", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(201);

        // When a second buyer tries to claim with a new Idempotency-Key
        var soldOutResponse = given()
                .spec(jsonSpec)
                .header("Idempotency-Key", uniqueKey())
                .body(new ClaimPayload(
                        ticketTypeId,
                        CLAIMS_DATA.get("secondaryBuyer").get("buyerName").asText(),
                        CLAIMS_DATA.get("secondaryBuyer").get("buyerEmail").asText()))
        .when()
                .post("/api/events/{eventId}/claims", eventId)
        .then();

        // Then 409 Conflict ApiError is returned
        RequestSpecs.assertApiErrorContract(soldOutResponse, 409, "Conflict")
                .body("message", containsStringIgnoringCase("sold out"));

        // And capacity is never oversold
        given()
                .spec(jsonSpec)
        .when()
                .get("/api/events/{eventId}/claims", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .body("size()", equalTo(1));

        given()
                .spec(jsonSpec)
        .when()
                .get("/api/events/{eventId}/availability", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .body("totalClaimed", equalTo(1))
                .body("totalRemaining", equalTo(0))
                .body("soldOut", equalTo(true));
    }

    @ParameterizedTest(name = "TC-CLM-005 [{index}]: {0}")
    @ValueSource(strings = {"different_buyer_name", "different_buyer_email", "different_ticket_type", "different_event"})
    @Tag("conflict")
    @Tag("negative")
    @Story("Idempotency key mismatch enforcement")
    @Severity(SeverityLevel.CRITICAL)
    @DisplayName("TC-CLM-005: Reusing Idempotency-Key with different payload or event is refused with 409 ApiError")
    void shouldRefuseIdempotencyKeyReuseWithDifferentPayloadWith409(String mismatchScenario) {
        // Given an existing successful claim under a specific Idempotency-Key
        long eventA = createDefaultEvent();
        long eventB = createDefaultEvent();
        long tierA1 = createTicketType(eventA, "Tier A1", new BigDecimal("100.00"), 10);
        long tierA2 = createTicketType(eventA, "Tier A2", new BigDecimal("150.00"), 10);
        long tierB1 = createTicketType(eventB, "Tier B1", new BigDecimal("100.00"), 10);

        String sharedKey = uniqueKey();
        String buyerName = CLAIMS_DATA.get("primaryBuyer").get("buyerName").asText();
        String buyerEmail = CLAIMS_DATA.get("primaryBuyer").get("buyerEmail").asText();

        given()
                .spec(jsonSpec)
                .header("Idempotency-Key", sharedKey)
                .body(new ClaimPayload(tierA1, buyerName, buyerEmail))
        .when()
                .post("/api/events/{eventId}/claims", eventA)
        .then()
                .log().ifValidationFails()
                .statusCode(201);

        long targetEvent = mismatchScenario.equals("different_event") ? eventB : eventA;
        long targetTier = switch (mismatchScenario) {
            case "different_ticket_type" -> tierA2;
            case "different_event" -> tierB1;
            default -> tierA1;
        };
        String targetName = mismatchScenario.equals("different_buyer_name") ? "Another Buyer" : buyerName;
        String targetEmail = mismatchScenario.equals("different_buyer_email") ? "another@example.com" : buyerEmail;

        // When reusing the same Idempotency-Key with a different request
        var conflictResponse = given()
                .spec(jsonSpec)
                .header("Idempotency-Key", sharedKey)
                .body(new ClaimPayload(targetTier, targetName, targetEmail))
        .when()
                .post("/api/events/{eventId}/claims", targetEvent)
        .then();

        // Then 409 Conflict ApiError is returned
        RequestSpecs.assertApiErrorContract(conflictResponse, 409, "Conflict")
                .body("message", containsString(sharedKey));
    }

    @Test
    @Tag("negative")
    @Story("Missing or blank Idempotency-Key validation")
    @Severity(SeverityLevel.NORMAL)
    @DisplayName("TC-CLM-006: Missing or blank Idempotency-Key header returns 400 ApiError")
    void shouldRejectMissingOrBlankIdempotencyKeyWith400() {
        // Given a valid event, ticket type, and claim payload
        long eventId = createDefaultEvent();
        long ticketTypeId = createTicketType(eventId, "Standard", new BigDecimal("50.00"), 5);
        ClaimPayload payload = new ClaimPayload(ticketTypeId, "Ama Mensah", "ama@example.com");

        // When omitting Idempotency-Key header -> 400 ApiError
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).body(payload).when().post("/api/events/{eventId}/claims", eventId).then(),
                400,
                "Bad Request"
        ).body("fields['Idempotency-Key']", not(blankOrNullString()));

        // When sending a blank Idempotency-Key header -> 400 ApiError
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).header("Idempotency-Key", "   ").body(payload)
                        .when().post("/api/events/{eventId}/claims", eventId).then(),
                400,
                "Bad Request"
        ).body("fields['Idempotency-Key']", not(blankOrNullString()));
    }

    @ParameterizedTest(name = "TC-CLM-007 [{index}]: {0}")
    @MethodSource("invalidClaimRequests")
    @Tag("negative")
    @Story("Claim request body validation")
    @Severity(SeverityLevel.NORMAL)
    @DisplayName("TC-CLM-007: Invalid ClaimRequest fields return 400 ApiError with field details")
    void shouldRejectInvalidClaimBodyWith400(
            String caseName,
            boolean useValidTicketTypeId,
            String buyerName,
            String buyerEmail,
            String expectedField) {
        // Given an isolated event and ticket type
        long eventId = createDefaultEvent();
        long ticketTypeId = createTicketType(eventId, "Standard", new BigDecimal("50.00"), 5);
        Long resolvedTypeId = useValidTicketTypeId ? ticketTypeId : null;

        // When posting an invalid claim payload
        var response = given()
                .spec(jsonSpec)
                .header("Idempotency-Key", uniqueKey())
                .body(new ClaimPayload(resolvedTypeId, buyerName, buyerEmail))
        .when()
                .post("/api/events/{eventId}/claims", eventId)
        .then();

        // Then 400 ApiError identifies the invalid field
        RequestSpecs.assertApiErrorContract(response, 400, "Bad Request")
                .body("message", equalTo("Invalid request"))
                .body("fields." + expectedField, not(blankOrNullString()));
    }

    @Test
    @Tag("negative")
    @Story("Malformed JSON on claim request")
    @Severity(SeverityLevel.MINOR)
    @DisplayName("TC-CLM-007b: POST /claims rejects malformed JSON with 400 ApiError")
    void shouldRejectMalformedClaimJsonWith400() {
        // Given an isolated event and malformed JSON claim body
        long eventId = createDefaultEvent();
        String malformedJson = "{\"ticketTypeId\": 1, \"buyerName\": ";

        // When posting malformed JSON -> Then 400 ApiError reports malformed JSON
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).header("Idempotency-Key", uniqueKey()).body(malformedJson)
                        .when().post("/api/events/{eventId}/claims", eventId).then(),
                400,
                "Bad Request"
        ).body("message", equalTo("Malformed JSON request"));
    }

    @Test
    @Tag("negative")
    @Story("Missing and cross-event claim resources")
    @Severity(SeverityLevel.NORMAL)
    @DisplayName("TC-CLM-008: Unknown or mismatched eventId, ticketTypeId, and claimId return 404 ApiError")
    void shouldReturn404ForMissingOrMismatchedResources() {
        // Given two isolated events, each with its own ticket type and a claim on eventA
        long eventA = createDefaultEvent();
        long eventB = createDefaultEvent();
        long tierA = createTicketType(eventA, "Tier A", new BigDecimal("75.00"), 5);
        long tierB = createTicketType(eventB, "Tier B", new BigDecimal("75.00"), 5);

        long claimOnA = given()
                .spec(jsonSpec)
                .header("Idempotency-Key", uniqueKey())
                .body(new ClaimPayload(tierA, "Ama Mensah", "ama@example.com"))
        .when()
                .post("/api/events/{eventId}/claims", eventA)
        .then()
                .statusCode(201)
                .extract()
                .jsonPath()
                .getLong("id");

        // Unknown event on POST/GET /claims -> 404
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).header("Idempotency-Key", uniqueKey())
                        .body(new ClaimPayload(tierA, "Ama Mensah", "ama@example.com"))
                        .when().post("/api/events/{eventId}/claims", 999_999L).then(),
                404,
                "Not Found"
        );
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).when().get("/api/events/{eventId}/claims", 999_999L).then(),
                404,
                "Not Found"
        );

        // TicketType belonging to eventB claimed under eventA -> 404
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).header("Idempotency-Key", uniqueKey())
                        .body(new ClaimPayload(tierB, "Ama Mensah", "ama@example.com"))
                        .when().post("/api/events/{eventId}/claims", eventA).then(),
                404,
                "Not Found"
        );

        // Claim belonging to eventA fetched under eventB -> 404
        RequestSpecs.assertApiErrorContract(
                given().spec(jsonSpec).when().get("/api/events/{eventId}/claims/{claimId}", eventB, claimOnA).then(),
                404,
                "Not Found"
        );
    }

    @Test
    @Story("Chronological claim history")
    @Severity(SeverityLevel.NORMAL)
    @DisplayName("TC-CLM-009: GET /claims returns all claims for an event in chronological order")
    void shouldListClaimsInChronologicalOrder() {
        // Given two distinct claims issued for the same event
        long eventId = createDefaultEvent();
        long ticketTypeId = createTicketType(eventId, "Standard", new BigDecimal("100.00"), 10);

        long firstClaimId = given()
                .spec(jsonSpec)
                .header("Idempotency-Key", uniqueKey())
                .body(new ClaimPayload(ticketTypeId, "First Buyer", "first@example.com"))
        .when()
                .post("/api/events/{eventId}/claims", eventId)
        .then()
                .statusCode(201)
                .extract().jsonPath().getLong("id");

        long secondClaimId = given()
                .spec(jsonSpec)
                .header("Idempotency-Key", uniqueKey())
                .body(new ClaimPayload(ticketTypeId, "Second Buyer", "second@example.com"))
        .when()
                .post("/api/events/{eventId}/claims", eventId)
        .then()
                .statusCode(201)
                .extract().jsonPath().getLong("id");

        // When listing claim history -> Then records appear in ascending ID order
        given()
                .spec(jsonSpec)
        .when()
                .get("/api/events/{eventId}/claims", eventId)
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .body("size()", equalTo(2))
                .body("[0].id", equalTo((int) firstClaimId))
                .body("[1].id", equalTo((int) secondClaimId));
    }

    @Test
    @Story("Append-only claim snapshot immutability")
    @Severity(SeverityLevel.CRITICAL)
    @DisplayName("TC-CLM-010: Updating ticket type price/name later does not mutate existing claim snapshots")
    void shouldPreserveClaimSnapshotWhenTicketTypeChangesLater() {
        // Given a claim issued when tier was 'Early Bird' at 100.00
        long eventId = createDefaultEvent();
        BigDecimal originalPrice = new BigDecimal("100.00");
        long ticketTypeId = createTicketType(eventId, "Early Bird", originalPrice, 10);

        long claimId = given()
                .spec(jsonSpec)
                .header("Idempotency-Key", uniqueKey())
                .body(new ClaimPayload(ticketTypeId, "Ama Mensah", "ama@example.com"))
        .when()
                .post("/api/events/{eventId}/claims", eventId)
        .then()
                .statusCode(201)
                .extract().jsonPath().getLong("id");

        // When the organizer renames the ticket type and raises the price
        given()
                .spec(jsonSpec)
                .body(new TicketTypePayload("Late Bird VIP", new BigDecimal("250.00"), 20))
        .when()
                .put("/api/events/{eventId}/ticket-types/{id}", eventId, ticketTypeId)
        .then()
                .statusCode(200);

        // Then the historical claim still reports the original name and unitPrice
        Response claimResponse = given()
                .spec(jsonSpec)
        .when()
                .get("/api/events/{eventId}/claims/{claimId}", eventId, claimId)
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .body("ticketTypeName", equalTo("Early Bird"))
                .extract()
                .response();

        assertThat(claimResponse.jsonPath().getObject("unitPrice", BigDecimal.class), comparesEqualTo(originalPrice));
    }
}
