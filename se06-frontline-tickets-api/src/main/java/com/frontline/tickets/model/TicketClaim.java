package com.frontline.tickets.model;

import java.math.BigDecimal;
import java.time.Instant;

public class TicketClaim {
    private final Long id;
    private final String ticketCode;
    private final Long eventId;
    private final Long ticketTypeId;
    private final String ticketTypeName;
    private final BigDecimal unitPrice;
    private final String buyerName;
    private final String buyerEmail;
    private final String idempotencyKey;
    private final Instant claimedAt;

    public TicketClaim(
            Long id,
            String ticketCode,
            Long eventId,
            Long ticketTypeId,
            String ticketTypeName,
            BigDecimal unitPrice,
            String buyerName,
            String buyerEmail,
            String idempotencyKey,
            Instant claimedAt) {
        this.id = id;
        this.ticketCode = ticketCode;
        this.eventId = eventId;
        this.ticketTypeId = ticketTypeId;
        this.ticketTypeName = ticketTypeName;
        this.unitPrice = unitPrice;
        this.buyerName = buyerName;
        this.buyerEmail = buyerEmail;
        this.idempotencyKey = idempotencyKey;
        this.claimedAt = claimedAt;
    }

    public Long getId() { return id; }
    public String getTicketCode() { return ticketCode; }
    public Long getEventId() { return eventId; }
    public Long getTicketTypeId() { return ticketTypeId; }
    public String getTicketTypeName() { return ticketTypeName; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public String getBuyerName() { return buyerName; }
    public String getBuyerEmail() { return buyerEmail; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public Instant getClaimedAt() { return claimedAt; }
}
