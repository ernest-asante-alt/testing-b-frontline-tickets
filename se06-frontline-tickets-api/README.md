# Frontline Tickets: Events & Claims API

REST API for Frontline Tickets built with Spring Boot 4.1 and Java 21, providing CRUD management for events and ticket types alongside retry-safe ticket claiming, claim history, and live event availability.

## Overview

The API extends the core events and ticket-types service with an idempotent ticket-claiming workflow designed for unreliable client connections. All existing event and ticket-type endpoints keep their original behavior, while claims are persisted in memory as append-only records so disputed purchases can always be reconstructed.

## Running It

Requires JDK 21 and Maven.

```bash
mvn spring-boot:run      # starts the API on http://localhost:8080
mvn test                 # runs unit, MockMvc, and REST Assured tests
```

- Swagger UI: `http://localhost:8080/swagger-ui.html`
- OpenAPI JSON: `http://localhost:8080/v3/api-docs`
- API design & rationale: [`DESIGN.md`](DESIGN.md)

## Existing Endpoints (Events & Ticket Types)

| Method | Path | What it does |
| --- | --- | --- |
| GET | `/api/events` | List all events |
| GET | `/api/events/{id}` | Fetch one event |
| POST | `/api/events` | Create an event |
| PUT | `/api/events/{id}` | Update an event |
| DELETE | `/api/events/{id}` | Delete an event |
| GET | `/api/events/{eventId}/ticket-types` | List an event's ticket types |
| GET | `/api/events/{eventId}/ticket-types/{id}` | Fetch one ticket type |
| POST | `/api/events/{eventId}/ticket-types` | Create a ticket type |
| PUT | `/api/events/{eventId}/ticket-types/{id}` | Update a ticket type |
| DELETE | `/api/events/{eventId}/ticket-types/{id}` | Delete a ticket type |

## New Endpoints (Ticket Claiming & Availability)

| Method | Path | What it does |
| --- | --- | --- |
| POST | `/api/events/{eventId}/claims` | Claim a ticket (requires `Idempotency-Key` header; `201` on create, `200` on safe retry) |
| GET | `/api/events/{eventId}/claims` | List claim history for an event (chronological) |
| GET | `/api/events/{eventId}/claims/{claimId}` | Fetch a single claim for an event |
| GET | `/api/events/{eventId}/availability` | Live remaining ticket counts per ticket type and event totals |

## Tests & Coverage Note

Test suites in `src/test/java/com/frontline/tickets/`:
- `EventApiTest` & `TicketTypeApiTest` — starter contract tests (untouched).
- `TicketClaimServiceTest` — unit tests for service business rules (retry safety, sold-out checks, price/tier snapshots, key mismatch, availability).
- `TicketClaimApiTest` — `MockMvc` API tests covering happy path (`201` + `Location`), retries (including retrying the last remaining ticket), `400` field/header/JSON validation, `404` missing or mismatched resources, `409` sold-out and key-mismatch conflicts, and availability.
- `TicketClaimRestAssuredTest` — `REST Assured` end-to-end HTTP tests and `/v3/api-docs` OpenAPI schema verification.

**What is not covered:**
- **Multi-threaded race testing:** The service synchronizes claim checks and writes (`claimLock`) to prevent concurrent overselling, but there is no multi-threaded stress test running simultaneous requests.
- **Persistence across restarts or multiple instances:** Claims and idempotency keys are stored in memory (`ConcurrentHashMap`), so restarting the server resets state.
- **Authentication, authorization, and rate limiting:** Out of scope for this API.
- **Retroactive ticket-type edits below claimed count:** Existing `PUT`/`DELETE` `/ticket-types` behavior was intentionally left untouched so no existing contract changes.
