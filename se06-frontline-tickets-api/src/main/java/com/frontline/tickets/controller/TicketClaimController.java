package com.frontline.tickets.controller;

import com.frontline.tickets.dto.ClaimRequest;
import com.frontline.tickets.dto.ClaimResponse;
import com.frontline.tickets.dto.EventAvailabilityResponse;
import com.frontline.tickets.service.TicketClaimService;
import com.frontline.tickets.service.TicketClaimService.ClaimOutcome;
import com.frontline.tickets.web.GlobalExceptionHandler.ApiError;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/events/{eventId}")
@Tag(name = "Ticket Claims & Availability", description = "Retry-safe ticket claiming, claim history, and live availability")
public class TicketClaimController {

    private final TicketClaimService service;

    public TicketClaimController(TicketClaimService service) {
        this.service = service;
    }

    @Operation(
            summary = "Claim a ticket for an event",
            description = "Issues a ticket for the specified event and ticket type. Safe to retry with the same Idempotency-Key and payload.")
    @ApiResponses({
            @ApiResponse(
                    responseCode = "201",
                    description = "Ticket claim created",
                    headers = @Header(name = "Location", description = "URI of the created claim", schema = @Schema(type = "string")),
                    content = @Content(schema = @Schema(implementation = ClaimResponse.class))),
            @ApiResponse(
                    responseCode = "200",
                    description = "Idempotent retry — returns the original claim without creating a duplicate",
                    headers = {
                            @Header(name = "Location", description = "URI of the existing claim", schema = @Schema(type = "string")),
                            @Header(name = "Idempotent-Replayed", description = "Set to true when replaying a previous claim", schema = @Schema(type = "boolean"))
                    },
                    content = @Content(schema = @Schema(implementation = ClaimResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid input or missing/blank Idempotency-Key", content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "404", description = "Event or ticket type not found", content = @Content(schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "409", description = "Ticket type sold out or Idempotency-Key reused with different request details", content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    @PostMapping("/claims")
    public ResponseEntity<ClaimResponse> claim(
            @PathVariable Long eventId,
            @Parameter(description = "Unique client key (e.g., UUID) guaranteeing retry-safe claiming", required = true)
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody ClaimRequest request) {

        ClaimOutcome outcome = service.claimTicket(eventId, idempotencyKey, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(outcome.claim().id())
                .toUri();

        if (outcome.replayed()) {
            return ResponseEntity.ok()
                    .location(location)
                    .header("Idempotent-Replayed", "true")
                    .body(outcome.claim());
        }
        return ResponseEntity.created(location).body(outcome.claim());
    }

    @Operation(summary = "List claim history for an event", description = "Returns all issued ticket claims for an event in chronological order.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Claim history returned"),
            @ApiResponse(responseCode = "404", description = "Event not found", content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    @GetMapping("/claims")
    public List<ClaimResponse> list(@PathVariable Long eventId) {
        return service.listForEvent(eventId);
    }

    @Operation(summary = "Get a single ticket claim", description = "Fetches one claim record belonging to the given event.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Claim found", content = @Content(schema = @Schema(implementation = ClaimResponse.class))),
            @ApiResponse(responseCode = "404", description = "Event or claim not found", content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    @GetMapping("/claims/{claimId}")
    public ClaimResponse get(@PathVariable Long eventId, @PathVariable Long claimId) {
        return service.get(eventId, claimId);
    }

    @Operation(summary = "Get live event ticket availability", description = "Returns remaining ticket counts per ticket type and overall event totals.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Availability returned", content = @Content(schema = @Schema(implementation = EventAvailabilityResponse.class))),
            @ApiResponse(responseCode = "404", description = "Event not found", content = @Content(schema = @Schema(implementation = ApiError.class)))
    })
    @GetMapping("/availability")
    public EventAvailabilityResponse availability(@PathVariable Long eventId) {
        return service.getAvailability(eventId);
    }
}
