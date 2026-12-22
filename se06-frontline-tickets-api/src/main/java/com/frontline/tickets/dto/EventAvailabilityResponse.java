package com.frontline.tickets.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

@Schema(description = "Live ticket availability breakdown for an event")
public record EventAvailabilityResponse(
        @Schema(example = "1") Long eventId,
        @Schema(example = "550") int totalCapacity,
        @Schema(example = "1") long totalClaimed,
        @Schema(example = "549") long totalRemaining,
        @Schema(example = "false") boolean soldOut,
        List<TicketTypeAvailability> ticketTypes) {

    @Schema(description = "Availability summary for a single ticket type/tier")
    public record TicketTypeAvailability(
            @Schema(example = "2") Long ticketTypeId,
            @Schema(example = "Early bird") String name,
            @Schema(example = "100.00") BigDecimal price,
            @Schema(example = "50") int capacity,
            @Schema(example = "1") long claimed,
            @Schema(example = "49") long remaining,
            @Schema(example = "false") boolean soldOut) {
    }
}
