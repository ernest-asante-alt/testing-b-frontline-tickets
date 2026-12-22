package com.frontline.tickets;

import com.frontline.tickets.dto.ClaimRequest;
import com.frontline.tickets.dto.EventAvailabilityResponse;
import com.frontline.tickets.exception.BadRequestException;
import com.frontline.tickets.exception.ConflictException;
import com.frontline.tickets.exception.NotFoundException;
import com.frontline.tickets.model.TicketClaim;
import com.frontline.tickets.model.TicketType;
import com.frontline.tickets.repository.EventRepository;
import com.frontline.tickets.repository.TicketClaimRepository;
import com.frontline.tickets.repository.TicketTypeRepository;
import com.frontline.tickets.service.TicketClaimService;
import com.frontline.tickets.service.TicketClaimService.ClaimOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class TicketClaimServiceTest {

    private EventRepository eventRepository;
    private TicketTypeRepository ticketTypeRepository;
    private TicketClaimRepository claimRepository;
    private TicketClaimService service;

    @BeforeEach
    void setUp() {
        eventRepository = new EventRepository();
        ticketTypeRepository = new TicketTypeRepository();
        claimRepository = new TicketClaimRepository();
        service = new TicketClaimService(claimRepository, ticketTypeRepository, eventRepository);
    }

    @Test
    void claimsTicketAndSnapshotsTierDetails() {
        ClaimRequest request = new ClaimRequest(2L, "Ama Mensah", "ama@example.com");

        ClaimOutcome outcome = service.claimTicket(1L, "key-1", request);

        assertFalse(outcome.replayed());
        assertEquals("Early bird", outcome.claim().ticketTypeName());
        assertEquals(new BigDecimal("100.00"), outcome.claim().unitPrice());
        assertEquals("FLT-1-0001", outcome.claim().ticketCode());

        // Price change later should not mutate historical claim snapshot
        ticketTypeRepository.save(new TicketType(2L, 1L, "Early bird v2", new BigDecimal("140.00"), 50));
        var history = service.listForEvent(1L);
        assertEquals(1, history.size());
        assertEquals("Early bird", history.getFirst().ticketTypeName());
        assertEquals(new BigDecimal("100.00"), history.getFirst().unitPrice());
    }

    @Test
    void retriesSafelyEvenForTheLastRemainingTicket() {
        // Event 2 ticket type 3 ("Conference pass") has capacity 5
        for (int i = 1; i <= 4; i++) {
            service.claimTicket(2L, "key-" + i, new ClaimRequest(3L, "Buyer " + i, "b" + i + "@example.com"));
        }

        ClaimRequest lastBuyer = new ClaimRequest(3L, "Last Buyer", "last@example.com");
        ClaimOutcome firstTry = service.claimTicket(2L, "last-key", lastBuyer);
        ClaimOutcome retry = service.claimTicket(2L, "last-key", lastBuyer);

        assertFalse(firstTry.replayed());
        assertTrue(retry.replayed());
        assertEquals(firstTry.claim().id(), retry.claim().id());
        assertEquals(firstTry.claim().ticketCode(), retry.claim().ticketCode());
        assertEquals(5, service.listForEvent(2L).size());

        // A 6th distinct request must be refused as sold out
        assertThrows(ConflictException.class, () ->
                service.claimTicket(2L, "key-6", new ClaimRequest(3L, "Sixth Buyer", "sixth@example.com")));
    }

    @Test
    void rejectsReusedIdempotencyKeyWithDifferentPayload() {
        service.claimTicket(1L, "shared-key", new ClaimRequest(1L, "Ama Mensah", "ama@example.com"));

        assertThrows(ConflictException.class, () ->
                service.claimTicket(1L, "shared-key", new ClaimRequest(1L, "Kwame Boateng", "kwame@example.com")));
    }

    @Test
    void rejectsBlankIdempotencyKey() {
        assertThrows(BadRequestException.class, () ->
                service.claimTicket(1L, "   ", new ClaimRequest(1L, "Ama Mensah", "ama@example.com")));
    }

    @Test
    void rejectsUnknownEventOrMismatchedTicketType() {
        ClaimRequest req = new ClaimRequest(3L, "Ama Mensah", "ama@example.com");

        assertThrows(NotFoundException.class, () -> service.claimTicket(99L, "k1", req));
        assertThrows(NotFoundException.class, () -> service.claimTicket(1L, "k2", req)); // type 3 belongs to event 2
    }

    @Test
    void calculatesLiveAvailabilityPerTicketTypeAndTotal() {
        service.claimTicket(2L, "k1", new ClaimRequest(3L, "Ama Mensah", "ama@example.com"));
        service.claimTicket(2L, "k2", new ClaimRequest(3L, "Kojo Asare", "kojo@example.com"));

        EventAvailabilityResponse availability = service.getAvailability(2L);

        assertEquals(5, availability.totalCapacity());
        assertEquals(2, availability.totalClaimed());
        assertEquals(3, availability.totalRemaining());
        assertFalse(availability.soldOut());
        assertEquals(1, availability.ticketTypes().size());
        assertEquals(3, availability.ticketTypes().getFirst().remaining());
    }

    @Test
    void repositoryRejectsDuplicateIdempotencyKeyWithoutLeakingClaim() {
        claimRepository.save(new TicketClaim(
                null, null, 1L, 2L, "Early bird", new BigDecimal("100.00"),
                "Ama Mensah", "ama@example.com", "dup-key", Instant.now()));

        assertThrows(IllegalStateException.class, () -> claimRepository.save(new TicketClaim(
                null, null, 1L, 2L, "Early bird", new BigDecimal("100.00"),
                "Kwame Boateng", "kwame@example.com", "dup-key", Instant.now())));

        assertEquals(1, claimRepository.findByEventId(1L).size());
    }
}
