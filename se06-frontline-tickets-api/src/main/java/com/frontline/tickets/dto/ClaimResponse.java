package com.frontline.tickets.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;

@Schema(description = "Issued ticket claim record")
public record ClaimResponse(
        @Schema(example = "1") Long id,
        @Schema(example = "FLT-1-0001") String ticketCode,
        @Schema(example = "1") Long eventId,
        @Schema(example = "2") Long ticketTypeId,
        @Schema(example = "Early bird") String ticketTypeName,
        @Schema(example = "100.00") BigDecimal unitPrice,
        @Schema(example = "Ama Mensah") String buyerName,
        @Schema(example = "ama.mensah@example.com") String buyerEmail,
        @Schema(example = "550e8400-e29b-41d4-a716-446655440000") String idempotencyKey,
        @Schema(example = "2026-12-17T09:00:00Z") Instant claimedAt) {
}
