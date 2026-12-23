package com.frontline.tickets.tests.contract;

import com.frontline.tickets.base.BaseTest;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Severity;
import io.qameta.allure.SeverityLevel;
import io.qameta.allure.Story;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;

@Epic("Frontline Tickets API")
@Feature("OpenAPI Contract Verification (/v3/api-docs)")
@Tag("contract")
@Tag("smoke")
class OpenApiContractTest extends BaseTest {

    @Test
    @Story("OpenAPI 3.1.0 paths and schemas")
    @Severity(SeverityLevel.CRITICAL)
    @DisplayName("TC-SPEC-001: GET /v3/api-docs exposes all expected paths and component schemas")
    void shouldExposeExpectedOpenApiPathsAndSchemas() {
        // Given the Frontline Tickets API is running
        // When fetching the live OpenAPI specification
        // Then OpenAPI 3.1.0 metadata, all paths, and core component schemas are published
        given()
                .spec(jsonSpec)
        .when()
                .get("/v3/api-docs")
        .then()
                .log().ifValidationFails()
                .statusCode(200)
                .contentType(ContentType.JSON)
                .body("openapi", equalTo("3.1.0"))
                .body("paths.'/api/events'", notNullValue())
                .body("paths.'/api/events/{id}'", notNullValue())
                .body("paths.'/api/events/{eventId}/ticket-types'", notNullValue())
                .body("paths.'/api/events/{eventId}/ticket-types/{id}'", notNullValue())
                .body("paths.'/api/events/{eventId}/claims'", notNullValue())
                .body("paths.'/api/events/{eventId}/claims/{claimId}'", notNullValue())
                .body("paths.'/api/events/{eventId}/availability'", notNullValue())
                .body("components.schemas.EventResponse", notNullValue())
                .body("components.schemas.TicketTypeResponse", notNullValue())
                .body("components.schemas.ClaimRequest", notNullValue())
                .body("components.schemas.ClaimResponse", notNullValue())
                .body("components.schemas.EventAvailabilityResponse", notNullValue())
                .body("components.schemas.TicketTypeAvailability", notNullValue())
                .body("components.schemas.ApiError", notNullValue());
    }
}
