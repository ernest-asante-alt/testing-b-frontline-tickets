package com.frontline.tickets.models;

import java.math.BigDecimal;

/**
 * Request body model for POST/PUT /api/events/{eventId}/ticket-types.
 */
public record TicketTypePayload(String name, BigDecimal price, Integer capacity) {
}
