# Frontline Tickets — API Design Note

This document lays out the API design for the new **claim-a-ticket** feature before any code changes are made. The goal is to keep the existing `/api/events` and `/api/events/{eventId}/ticket-types` endpoints working exactly as they do today while adding reliable, retry-safe ticket claiming and full claim history.

---

## 1. Resource Model

The starter API already has two resources:
- **Event** (`id`, `name`, `venue`, `startsAt`)
- **TicketType** (`id`, `eventId`, `name`, `price`, `capacity`)

Notice that `capacity` and `price` already live on `TicketType` (for example, *General admission* or *Early bird*). To issue tickets safely and keep a reliable audit trail for disputed purchases, we add one new resource:

- **TicketClaim**
  - `id` — unique claim ID
  - `ticketCode` — human-readable reference code for the issued ticket (e.g., `FLT-1-0001`)
  - `eventId` — the event being claimed for
  - `ticketTypeId` — the ticket type/category being claimed
  - `ticketTypeName` — snapshot of the ticket type's name at the time of claim
  - `unitPrice` — snapshot of the price at the time of claim
  - `buyerName` — buyer's full name
  - `buyerEmail` — buyer's email address
  - `idempotencyKey` — the client's key used to protect against duplicate retries
  - `claimedAt` — timestamp when the ticket was issued

**Why is `ticketTypeId` required on a claim?**  
In the existing API, capacity and price live on `TicketType` (e.g., *General admission* or *Early bird*), not on `Event` directly. Requiring `ticketTypeId` makes it clear which capacity pool and price the buyer is claiming, and keeps the contract ready for tiered ticket categories without changing anything later.

**Why snapshot `ticketTypeName` and `unitPrice`?**  
If an organizer updates a ticket type's price or name later (or even removes the ticket type), existing claim records still show the exact price and category the buyer actually got. Claim records are append-only (never overwritten or deleted), and `GET /api/events/{eventId}/claims` returns them in chronological order so any disputed purchase can always be reconstructed.

---

## 2. Endpoints, Verbs & Status Codes

All new endpoints live under `/api/events/{eventId}` and leave existing endpoints untouched.

| Verb | URI | Purpose | Success Status | Error Statuses |
| --- | --- | --- | --- | --- |
| `POST` | `/api/events/{eventId}/claims` | Claim a ticket for an event (requires `Idempotency-Key` header) | `201 Created` (with `Location` header) on first claim; `200 OK` (with `Location` header) on safe retry | `400`, `404`, `409` |
| `GET` | `/api/events/{eventId}/claims` | List all claims (claim history) for an event | `200 OK` | `404` |
| `GET` | `/api/events/{eventId}/claims/{claimId}` | Fetch one specific claim for an event | `200 OK` | `404` |
| `GET` | `/api/events/{eventId}/availability` | Live remaining capacity per ticket type and event totals | `200 OK` | `404` |

### Status Code Choices

- **`201 Created`** (first successful claim): A new `TicketClaim` was created. Includes a `Location` header pointing to `/api/events/{eventId}/claims/{claimId}` and returns the created claim DTO.
- **`200 OK`** (repeated identical request): No new ticket was created. Returns the exact original claim DTO, the `Location` header to that claim, and `Idempotent-Replayed: true`.
- **`400 Bad Request`**: The request is invalid (missing/blank `Idempotency-Key` header, missing/blank buyer name, invalid email, null `ticketTypeId`, or malformed JSON). Uses the existing `ApiError` shape with field-level details.
- **`404 Not Found`**: The `eventId` does not exist, the `ticketTypeId` does not exist (or belongs to a different event), or the `claimId` does not exist for that event.
- **`409 Conflict`**: The request is valid and the resources exist, but business state blocks it:
  1. **Sold out** — the chosen ticket type has no remaining capacity.
  2. **Idempotency key conflict** — the client reused an `Idempotency-Key` with a different event, ticket type, or buyer details.

---

## 3. Request & Response Examples

### Claim a Ticket
**Request:**
```http
POST /api/events/1/claims
Content-Type: application/json
Idempotency-Key: 550e8400-e29b-41d4-a716-446655440000

{
  "ticketTypeId": 2,
  "buyerName": "Ama Mensah",
  "buyerEmail": "ama.mensah@example.com"
}
```

**Response (`201 Created` on first request, `200 OK` on retry):**
```http
Location: /api/events/1/claims/1
```
```json
{
  "id": 1,
  "ticketCode": "FLT-1-0001",
  "eventId": 1,
  "ticketTypeId": 2,
  "ticketTypeName": "Early bird",
  "unitPrice": 100.00,
  "buyerName": "Ama Mensah",
  "buyerEmail": "ama.mensah@example.com",
  "idempotencyKey": "550e8400-e29b-41d4-a716-446655440000",
  "claimedAt": "2026-12-17T09:00:00Z"
}
```

### Error Shape (Consistent with Existing API)
All `400`, `404`, and `409` errors use the existing `ApiError` contract:
```json
{
  "timestamp": "2026-12-17T09:00:00Z",
  "status": 409,
  "error": "Conflict",
  "message": "Ticket type 'Conference pass' for event 2 is sold out",
  "fields": {}
}
```
Validation errors (`400`) populate `fields`, for example:
```json
{
  "timestamp": "2026-12-17T09:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Invalid request",
  "fields": {
    "buyerEmail": "must be a well-formed email address"
  }
}
```

---

## 4. Exactly What Happens When the Same Request Arrives Twice (Retry-Safety)

To keep claiming safe over unreliable connections, the client generates a unique `Idempotency-Key` (for example, a UUID per checkout click) and sends it in the `Idempotency-Key` header. If the network drops before the browser receives the response, the browser retries with the **same** `Idempotency-Key` and **same** JSON body.

Inside the **service layer**, here is the exact flow:

1. **Validate inputs & check resources:**  
   Spring validates the request body and header (`400` if invalid). The service verifies the event exists and that the requested `ticketTypeId` belongs to that event (`404` if not).
2. **Check the idempotency store (inside a synchronized service-layer block so retries and concurrent requests cannot race):**
   - **Case A — Key has NOT been seen before:**
     1. Count existing claims for this `ticketTypeId`.
     2. If `claimedCount >= capacity`, do **not** save a claim or lock the key — throw a `409 Conflict` ("sold out").
     3. Otherwise, save the new `TicketClaim` and index `idempotencyKey -> claimId`.
     4. Return `201 Created` with the `Location` header and the new claim.
   - **Case B — Key HAS been seen before, and the request matches:**  
     *(Same `eventId`, `ticketTypeId`, `buyerName`, and `buyerEmail`.)*
     1. Because this check happens **before** the capacity check, retrying a claim for the **very last remaining ticket** still succeeds safely instead of falsely failing with `409 Sold Out`.
     2. Do **not** check capacity again and do **not** issue a second ticket.
     3. Look up the originally created `TicketClaim` by `claimId`.
     4. Return `200 OK` with `Idempotent-Replayed: true`, the `Location` header, and the exact same claim payload.
     5. **System state after retry:** Still only **1** `TicketClaim` in the repository, and remaining capacity is still reduced by **1**, not 2.
   - **Case C — Key HAS been seen before, but the request is different:**  
     *(e.g., same `Idempotency-Key`, but different event, ticket type, or buyer.)*
     1. Throw a `409 Conflict` explaining that the idempotency key was already used for a different claim request. This catches client bugs instead of silently returning someone else's or the wrong tier's ticket.

### Why this approach?
- **Fits the current architecture and scales to a database:** Works cleanly with the starter's in-memory repositories and transfers directly to a SQL `UNIQUE` constraint later.
- **Only successful claims are recorded as idempotent outcomes:** A temporary validation mistake (`400`) or sold-out error (`409`) never permanently burns the client's key.
- **Thread-safe:** Synchronizing the check-and-insert block in the service layer ensures two simultaneous requests for the last seat—or two simultaneous retries with the same key—never oversell or double-issue.

---

## 5. How This Design Absorbs Future Ticket Tiers (Without a Rewrite)

Frontline Tickets plans to roll out tiered ticket categories (e.g., *Standard*, *VIP*), each with its own capacity and price.

- Because our claim endpoint takes `ticketTypeId` in the request body and `TicketType` **already** holds `name`, `price`, and `capacity`, tiered categories fit directly into the existing model.
- Capacity is checked **per `ticketTypeId`**, so *VIP* selling out never blocks *General admission* (and vice versa).
- `TicketClaim` snapshots `ticketTypeName` and `unitPrice` when claimed, so introducing new tiers or changing tier prices never breaks historical claims or requires changing the claim URIs, DTOs, or controller.

---

## 6. One Improvement Beyond the Brief: Live Availability Endpoint

Once tickets can be claimed, `GET /api/events/{eventId}/ticket-types` still only returns each ticket type's static `capacity` (to keep existing endpoint contracts unchanged for the website). That means the website has no way to tell buyers how many tickets are actually left—or show a "Sold Out" badge—until a buyer tries to claim and gets a `409`.

Adding **`GET /api/events/{eventId}/availability`** solves this cleanly:
- Returns each ticket type's `capacity`, `claimed`, `remaining`, and `soldOut` status, plus event-wide totals.
- Keeps existing `/api/events/{eventId}/ticket-types` responses 100% untouched.
- Automatically works as new ticket tiers (Standard, VIP, etc.) are added.
