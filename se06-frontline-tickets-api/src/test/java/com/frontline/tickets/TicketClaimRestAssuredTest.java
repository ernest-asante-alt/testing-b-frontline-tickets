package com.frontline.tickets;

import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class TicketClaimRestAssuredTest {

    @LocalServerPort
    private int port;

    @BeforeEach
    void setUp() {
        RestAssured.port = port;
    }

    @Test
    void fullHttpClaimRetryAndAvailabilityFlow() {
        String body = """
                {
                  "ticketTypeId": 2,
                  "buyerName": "Kofi Mensah",
                  "buyerEmail": "kofi@example.com"
                }
                """;

        int claimId = given()
                .contentType(ContentType.JSON)
                .header("Idempotency-Key", "http-retry-1")
                .body(body)
        .when()
                .post("/api/events/1/claims")
        .then()
                .statusCode(201)
                .header("Location", endsWith("/api/events/1/claims/1"))
                .body("ticketCode", equalTo("FLT-1-0001"))
                .extract()
                .path("id");

        // Retry over real HTTP returns 200 and same claim ID
        given()
                .contentType(ContentType.JSON)
                .header("Idempotency-Key", "http-retry-1")
                .body(body)
        .when()
                .post("/api/events/1/claims")
        .then()
                .statusCode(200)
                .header("Idempotent-Replayed", equalTo("true"))
                .body("id", equalTo(claimId));

        // Live availability reflects 1 claimed out of 50 Early bird tickets
        given()
        .when()
                .get("/api/events/1/availability")
        .then()
                .statusCode(200)
                .body("totalClaimed", equalTo(1))
                .body("ticketTypes.find { it.ticketTypeId == 2 }.remaining", equalTo(49));
    }

    @Test
    void openApiDocsIncludeClaimEndpointsAndErrorSchema() {
        given()
        .when()
                .get("/v3/api-docs")
        .then()
                .statusCode(200)
                .body("paths.'/api/events/{eventId}/claims'", notNullValue())
                .body("paths.'/api/events/{eventId}/availability'", notNullValue())
                .body("components.schemas.ApiError", notNullValue())
                .body("components.schemas.ClaimRequest", notNullValue())
                .body("components.schemas.ClaimResponse", notNullValue());
    }
}
