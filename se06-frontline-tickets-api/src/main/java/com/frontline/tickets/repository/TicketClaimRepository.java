package com.frontline.tickets.repository;

import com.frontline.tickets.model.TicketClaim;
import org.springframework.stereotype.Repository;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Repository
public class TicketClaimRepository {

    private final Map<Long, TicketClaim> store = new ConcurrentHashMap<>();
    private final Map<String, Long> claimsByIdempotencyKey = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();

    public List<TicketClaim> findByEventId(Long eventId) {
        return store.values().stream()
                .filter(c -> c.getEventId().equals(eventId))
                .sorted(Comparator.comparing(TicketClaim::getId))
                .toList();
    }

    public Optional<TicketClaim> findById(Long id) {
        return Optional.ofNullable(store.get(id));
    }

    public Optional<TicketClaim> findByIdempotencyKey(String idempotencyKey) {
        Long claimId = claimsByIdempotencyKey.get(idempotencyKey);
        return claimId == null ? Optional.empty() : Optional.ofNullable(store.get(claimId));
    }

    public long countByEventIdAndTicketTypeId(Long eventId, Long ticketTypeId) {
        return store.values().stream()
                .filter(c -> c.getEventId().equals(eventId) && c.getTicketTypeId().equals(ticketTypeId))
                .count();
    }

    public TicketClaim save(TicketClaim claim) {
        Long id = claim.getId() != null ? claim.getId() : sequence.incrementAndGet();
        String ticketCode = claim.getTicketCode() != null
                ? claim.getTicketCode()
                : String.format("FLT-%d-%04d", claim.getEventId(), id);

        TicketClaim saved = new TicketClaim(
                id,
                ticketCode,
                claim.getEventId(),
                claim.getTicketTypeId(),
                claim.getTicketTypeName(),
                claim.getUnitPrice(),
                claim.getBuyerName(),
                claim.getBuyerEmail(),
                claim.getIdempotencyKey(),
                claim.getClaimedAt()
        );
        store.put(id, saved);
        Long existingId = claimsByIdempotencyKey.putIfAbsent(saved.getIdempotencyKey(), id);
        if (existingId != null && !existingId.equals(id)) {
            store.remove(id);
            throw new IllegalStateException("Duplicate idempotency key: " + saved.getIdempotencyKey());
        }
        return saved;
    }
}
