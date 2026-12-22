package com.frontline.tickets.models;

/**
 * Request body model for POST /api/events/{eventId}/claims.
 */
public record ClaimPayload(Long ticketTypeId, String buyerName, String buyerEmail) {
}
