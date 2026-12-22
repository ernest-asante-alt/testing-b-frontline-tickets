package com.frontline.tickets.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@Schema(description = "Request payload to claim a single ticket for an event")
public record ClaimRequest(
        @Schema(description = "ID of the ticket type/tier being claimed", example = "2")
        @NotNull Long ticketTypeId,

        @Schema(description = "Full name of the buyer", example = "Ama Mensah")
        @NotBlank String buyerName,

        @Schema(description = "Email address of the buyer", example = "ama.mensah@example.com")
        @NotBlank @Email String buyerEmail) {
}
