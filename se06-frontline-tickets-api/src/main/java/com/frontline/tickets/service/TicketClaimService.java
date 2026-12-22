package com.frontline.tickets.service;

import com.frontline.tickets.dto.ClaimRequest;
import com.frontline.tickets.dto.ClaimResponse;
import com.frontline.tickets.dto.EventAvailabilityResponse;
import com.frontline.tickets.dto.EventAvailabilityResponse.TicketTypeAvailability;
import com.frontline.tickets.exception.BadRequestException;
import com.frontline.tickets.exception.ConflictException;
import com.frontline.tickets.exception.NotFoundException;
import com.frontline.tickets.model.TicketClaim;
import com.frontline.tickets.model.TicketType;
import com.frontline.tickets.repository.EventRepository;
import com.frontline.tickets.repository.TicketClaimRepository;
import com.frontline.tickets.repository.TicketTypeRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class TicketClaimService {

    public record ClaimOutcome(ClaimResponse claim, boolean replayed) {}

    private final TicketClaimRepository claims;
    private final TicketTypeRepository ticketTypes;
    private final EventRepository events;
    private final Object claimLock = new Object();

    public TicketClaimService(
            TicketClaimRepository claims,
            TicketTypeRepository ticketTypes,
            EventRepository events) {
        this.claims = claims;
        this.ticketTypes = ticketTypes;
        this.events = events;
    }

    public ClaimOutcome claimTicket(Long eventId, String idempotencyKey, ClaimRequest request) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BadRequestException("Invalid request", Map.of("Idempotency-Key", "must not be blank"));
        }

        String normalizedKey = idempotencyKey.trim();
        String buyerName = request.buyerName().trim();
        String buyerEmail = request.buyerEmail().trim();

        // Synchronize lookup, idempotency check, capacity check, and save as one atomic unit.
        synchronized (claimLock) {
            TicketType ticketType = findTicketType(eventId, request.ticketTypeId());

            Optional<TicketClaim> existing = claims.findByIdempotencyKey(normalizedKey);
            if (existing.isPresent()) {
                TicketClaim previous = existing.get();
                if (!matchesRequest(previous, eventId, request.ticketTypeId(), buyerName, buyerEmail)) {
                    throw new ConflictException(
                            "Idempotency-Key '" + normalizedKey + "' was already used for a different claim request");
                }
                return new ClaimOutcome(toResponse(previous), true);
            }

            long issuedCount = claims.countByEventIdAndTicketTypeId(eventId, ticketType.getId());
            if (issuedCount >= ticketType.getCapacity()) {
                throw new ConflictException(
                        "Ticket type '" + ticketType.getName() + "' for event " + eventId + " is sold out");
            }

            TicketClaim created = claims.save(new TicketClaim(
                    null,
                    null,
                    eventId,
                    ticketType.getId(),
                    ticketType.getName(),
                    ticketType.getPrice(),
                    buyerName,
                    buyerEmail,
                    normalizedKey,
                    Instant.now()
            ));
            return new ClaimOutcome(toResponse(created), false);
        }
    }

    public List<ClaimResponse> listForEvent(Long eventId) {
        requireEvent(eventId);
        return claims.findByEventId(eventId).stream()
                .map(TicketClaimService::toResponse)
                .toList();
    }

    public ClaimResponse get(Long eventId, Long claimId) {
        requireEvent(eventId);
        return claims.findById(claimId)
                .filter(c -> c.getEventId().equals(eventId))
                .map(TicketClaimService::toResponse)
                .orElseThrow(() -> new NotFoundException("Claim " + claimId + " not found for event " + eventId));
    }

    public EventAvailabilityResponse getAvailability(Long eventId) {
        requireEvent(eventId);
        List<TicketType> types = ticketTypes.findByEventId(eventId);

        List<TicketTypeAvailability> typeSummaries = types.stream()
                .map(t -> {
                    long claimed = claims.countByEventIdAndTicketTypeId(eventId, t.getId());
                    long remaining = Math.max(0, t.getCapacity() - claimed);
                    return new TicketTypeAvailability(
                            t.getId(),
                            t.getName(),
                            t.getPrice(),
                            t.getCapacity(),
                            claimed,
                            remaining,
                            remaining == 0
                    );
                })
                .toList();

        int totalCapacity = typeSummaries.stream().mapToInt(TicketTypeAvailability::capacity).sum();
        long totalClaimed = typeSummaries.stream().mapToLong(TicketTypeAvailability::claimed).sum();
        long totalRemaining = typeSummaries.stream().mapToLong(TicketTypeAvailability::remaining).sum();

        return new EventAvailabilityResponse(
                eventId,
                totalCapacity,
                totalClaimed,
                totalRemaining,
                totalRemaining == 0,
                typeSummaries
        );
    }

    private TicketType findTicketType(Long eventId, Long ticketTypeId) {
        requireEvent(eventId);
        return ticketTypes.findById(ticketTypeId)
                .filter(t -> t.getEventId().equals(eventId))
                .orElseThrow(() -> new NotFoundException(
                        "Ticket type " + ticketTypeId + " not found for event " + eventId));
    }

    private void requireEvent(Long eventId) {
        if (!events.existsById(eventId)) {
            throw new NotFoundException("Event " + eventId + " not found");
        }
    }

    private static boolean matchesRequest(
            TicketClaim existing,
            Long eventId,
            Long ticketTypeId,
            String buyerName,
            String buyerEmail) {
        return existing.getEventId().equals(eventId)
                && existing.getTicketTypeId().equals(ticketTypeId)
                && existing.getBuyerName().equals(buyerName)
                && existing.getBuyerEmail().equals(buyerEmail);
    }

    private static ClaimResponse toResponse(TicketClaim c) {
        return new ClaimResponse(
                c.getId(),
                c.getTicketCode(),
                c.getEventId(),
                c.getTicketTypeId(),
                c.getTicketTypeName(),
                c.getUnitPrice(),
                c.getBuyerName(),
                c.getBuyerEmail(),
                c.getIdempotencyKey(),
                c.getClaimedAt()
        );
    }
}
