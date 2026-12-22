package com.frontline.tickets.models;

/**
 * Request body model for POST /api/events and PUT /api/events/{id}.
 */
public record EventPayload(String name, String venue, String startsAt) {
}
