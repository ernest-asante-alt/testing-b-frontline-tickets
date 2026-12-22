# Frontline Tickets — API Test Plan (`SE07`)

## 1. Purpose & Scope
This test plan defines the black-box exploratory and automated API test suite for the **Frontline Tickets: Events & Claims API** (`se06-frontline-tickets-api`). All verification runs over HTTP against the running API **without modifying a single line of application code**.

The suite proves that:
1. All **Events** and **Ticket Types** CRUD endpoints (`GET`, `POST`, `PUT`, `DELETE`) honor the OpenAPI 3.1.0 contract.
2. **Retry-safe ticket claiming** (`POST /api/events/{eventId}/claims` with `Idempotency-Key`) never issues a duplicate ticket or double-decrements remaining capacity—even when retrying the very last ticket.
3. **Conflict rules** (`409 Conflict`) refuse claims for sold-out ticket types and refuse `Idempotency-Key` reuse with mismatched request details.
4. **Live availability & append-only claim history** remain accurate, and historical claims preserve snapshotted tier names and prices.
5. **Assertions are forward-compatible**: tests verify required contract fields, headers, and `ApiError` shapes rather than strict full-payload equality, so future ticket-tier fields will not break unrelated tests.

---

## 2. Tools & Responsibilities
**REST Assured + JUnit 5** is the sole automated test suite executed locally, in Docker, and in GitHub Actions. **Postman** is included strictly as a companion collection for manual exploratory checks (not run in CI).

| Tool | Role in This Project | Location |
| --- | --- | --- |
| **REST Assured + JUnit 5 (Maven)** | Primary automated black-box HTTP regression suite (`given / when / then`, independent tests, pinned versions) | `se07-api-testing/` |
| **Postman** | Companion collection for manual API exploration and sanity checks (not used for automated CI testing) | `se07-api-testing/postman/frontline-tickets.postman_collection.json` |
| **Allure Report** | Visual HTML test report generated automatically on every REST Assured run without reading console logs | Generated via `allure-maven` & published in CI |
| **Docker** | Containerizes the `se07-api-testing` REST Assured suite for reproducible execution against any `API_BASE_URL` | `Dockerfile` |
| **GitHub Actions** | Boots the untouched SE06 API on every push, runs the containerized REST Assured suite, fails red on any failure, and uploads Allure + Surefire reports | `.github/workflows/api-tests.yml` |

---

## 3. Endpoints & Methods in Scope
Derived directly from the live OpenAPI description (`GET /v3/api-docs`):

### 3.1 Events (`/api/events`)
| Method | Endpoint | Success Status & Headers | Error Statuses Covered |
| --- | --- | --- | --- |
| `GET` | `/api/events` | `200 OK` | — |
| `GET` | `/api/events/{id}` | `200 OK` | `400` (non-numeric ID), `404` (unknown ID) |
| `POST` | `/api/events` | `201 Created`, `Location: .../api/events/{id}` | `400` (blank `name`/`venue`, null `startsAt`, malformed JSON) |
| `PUT` | `/api/events/{id}` | `200 OK` | `400` (invalid payload), `404` (unknown ID) |
| `DELETE` | `/api/events/{id}` | `204 No Content` | `404` (unknown ID) |

### 3.2 Ticket Types (`/api/events/{eventId}/ticket-types`)
| Method | Endpoint | Success Status & Headers | Error Statuses Covered |
| --- | --- | --- | --- |
| `GET` | `/api/events/{eventId}/ticket-types` | `200 OK` | `404` (unknown `eventId`) |
| `GET` | `/api/events/{eventId}/ticket-types/{id}` | `200 OK` | `404` (unknown `eventId`, unknown `id`, or `id` belonging to a different event) |
| `POST` | `/api/events/{eventId}/ticket-types` | `201 Created`, `Location: .../api/events/{eventId}/ticket-types/{id}` | `400` (blank `name`, negative `price`, `capacity < 1`, null `price`), `404` (unknown `eventId`) |
| `PUT` | `/api/events/{eventId}/ticket-types/{id}` | `200 OK` | `400` (invalid payload), `404` (unknown or cross-event resource) |
| `DELETE` | `/api/events/{eventId}/ticket-types/{id}` | `204 No Content` | `404` (unknown or cross-event resource) |

### 3.3 Ticket Claims & Availability (`/api/events/{eventId}/claims`, `/availability`)
| Method | Endpoint | Success Status & Headers | Error Statuses Covered |
| --- | --- | --- | --- |
| `POST` | `/api/events/{eventId}/claims` | `201 Created` + `Location` (first claim); `200 OK` + `Location` + `Idempotent-Replayed: true` (identical retry) | `400` (missing/blank `Idempotency-Key`, invalid `buyerEmail`, blank `buyerName`, null `ticketTypeId`, malformed JSON), `404` (unknown `eventId`, unknown `ticketTypeId`, or `ticketTypeId` owned by another event), `409` (sold out, or `Idempotency-Key` reused with different payload/event) |
| `GET` | `/api/events/{eventId}/claims` | `200 OK` (chronological list) | `404` (unknown `eventId`) |
| `GET` | `/api/events/{eventId}/claims/{claimId}` | `200 OK` | `404` (unknown `eventId`, unknown `claimId`, or claim owned by another event) |
| `GET` | `/api/events/{eventId}/availability` | `200 OK` | `404` (unknown `eventId`) |

### 3.4 OpenAPI Contract
| Method | Endpoint | Purpose |
| --- | --- | --- |
| `GET` | `/v3/api-docs` | Verify OpenAPI 3.1.0 paths and component schemas (`EventResponse`, `TicketTypeResponse`, `ClaimRequest`, `ClaimResponse`, `EventAvailabilityResponse`, `TicketTypeAvailability`, `ApiError`) |

---

## 4. Business-Critical Guarantee Tests (Explicit Proof Mapping)

### 4.1 Retry-Safety Guarantee (Repeated Claim Creates No Second Ticket)
- **Test Class:** `com.frontline.tickets.tests.TicketClaimAndAvailabilityApiTest`
- **Test Method 1:** `shouldReplayIdenticalClaimWithoutIssuingDuplicateTicket()`
  - **Given:** A freshly created event and ticket type with `capacity = 3`, and a unique UUID `Idempotency-Key`.
  - **When:** `POST /api/events/{eventId}/claims` is sent once, then retried with the **exact same** `Idempotency-Key` and JSON body.
  - **Then:**
    1. First call returns `201 Created`, a `Location` header ending with `/api/events/{eventId}/claims/{claimId}`, and a `ClaimResponse` matching the OpenAPI contract (`id`, `ticketCode` matching `FLT-<eventId>-\d{4}`, snapshotted `ticketTypeName` and `unitPrice`, `buyerName`, `buyerEmail`, `idempotencyKey`, `claimedAt`).
    2. Second call returns `200 OK`, the **same** `Location` header, `Idempotent-Replayed: true`, and the **exact same** `id`, `ticketCode`, and `claimedAt`.
    3. `GET /api/events/{eventId}/claims` contains **exactly 1** claim record.
    4. `GET /api/events/{eventId}/availability` reports `totalClaimed == 1` and `remaining == 2` (inventory was decremented once, not twice).
- **Test Method 2:** `shouldAllowSafeRetryForLastRemainingTicket()`
  - **Given:** A freshly created event and ticket type with `capacity = 1`, claimed once so `remaining == 0` (`soldOut == true`).
  - **When:** The client retries `POST /api/events/{eventId}/claims` with the **same** `Idempotency-Key` and payload.
  - **Then:** Returns `200 OK` with `Idempotent-Replayed: true` and the original claim (proving idempotency check executes *before* capacity check), and `GET /api/events/{eventId}/claims` still has `1` claim.

### 4.2 Conflict Refusal Guarantee (Sold-Out & Key Mismatch Refused with `409`)
- **Test Class:** `com.frontline.tickets.tests.TicketClaimAndAvailabilityApiTest`
- **Test Method 1:** `shouldRefuseClaimWith409WhenTicketTypeIsSoldOut()`
  - **Given:** A freshly created event and ticket type with `capacity = 1`, where 1 valid claim has already succeeded (`remaining == 0`).
  - **When:** A second buyer sends `POST /api/events/{eventId}/claims` with a **new** `Idempotency-Key`.
  - **Then:**
    1. Returns `409 Conflict`.
    2. Body matches `ApiError` contract (`timestamp` non-null, `status == 409`, `error == "Conflict"`, `message` containing `"sold out"`, `fields` map present).
    3. `GET /api/events/{eventId}/claims` still has `1` claim, and `GET /api/events/{eventId}/availability` shows `remaining == 0` and `soldOut == true`.
- **Test Method 2:** `shouldRefuseIdempotencyKeyReuseWithDifferentRequestWith409()`
  - **Given:** A successful claim issued with `Idempotency-Key = K`.
  - **When:** Another `POST /api/events/{eventId}/claims` reuses `K` with a different `buyerEmail`, `buyerName`, `ticketTypeId`, or `eventId`.
  - **Then:** Returns `409 Conflict` with `ApiError` (`status == 409`, `error == "Conflict"`, `message` referencing the reused key), and no duplicate claim is created.

---

## 5. Complete Scenario Matrix

### 5.1 `EventApiTest` (`/api/events`)
- `shouldListEvents()`: `GET /api/events` -> `200`, non-empty array with `id`, `name`, `venue`, `startsAt`.
- `shouldCreateAndFetchEvent()`: `POST /api/events` -> `201`, `Location` header `/api/events/{id}`, body matches; `GET /api/events/{id}` -> `200`.
- `shouldUpdateEvent()`: `PUT /api/events/{id}` -> `200`, updated fields reflected on subsequent `GET`.
- `shouldDeleteEvent()`: `DELETE /api/events/{id}` -> `204`; subsequent `GET /api/events/{id}` -> `404` `ApiError`.
- `shouldRejectInvalidEventPayloadWith400()`: Blank `name`, blank `venue`, null `startsAt` -> `400` `ApiError` with `fields.name`, `fields.venue`, `fields.startsAt`.
- `shouldRejectMalformedJsonWith400()`: Invalid JSON body -> `400` `ApiError` (`message == "Malformed JSON request"`).
- `shouldReturn404ForMissingEventOnGetPutDelete()`: Unknown ID on `GET`, `PUT`, `DELETE` -> `404` `ApiError`.
- `shouldReturn400ForNonNumericEventId()`: `GET /api/events/abc` -> `400` `ApiError` with `fields.id`.

### 5.2 `TicketTypeApiTest` (`/api/events/{eventId}/ticket-types`)
- `shouldCreateListGetUpdateAndDeleteTicketType()`: Full CRUD lifecycle (`POST` `201` + `Location`, `GET` list `200`, `GET` single `200`, `PUT` `200`, `DELETE` `204`, `GET` after delete `404`).
- `shouldEnforceEventScopeIsolationWith404()`: Accessing/updating/deleting Event A's ticket type via Event B's URL returns `404` `ApiError`.
- `shouldRejectInvalidTicketTypeWith400()`: Blank `name`, negative `price`, `capacity < 1` -> `400` `ApiError` with populated `fields`.
- `shouldReturn404ForUnknownEventOnTicketTypeEndpoints()`: `GET`/`POST`/`PUT`/`DELETE` against unknown `eventId` -> `404` `ApiError`.

### 5.3 `TicketClaimAndAvailabilityApiTest` (`/api/events/{eventId}/claims`, `/availability`)
- `shouldClaimTicketAndExposeInHistoryAndAvailability()`: `POST` `201` + `Location` + `ClaimResponse` fields, `GET /claims` includes claim, `GET /availability` decrements `remaining` and increments `totalClaimed`.
- `shouldReplayIdenticalClaimWithoutIssuingDuplicateTicket()` *(Retry-safety proof #1)*.
- `shouldAllowSafeRetryForLastRemainingTicket()` *(Retry-safety proof #2)*.
- `shouldRefuseClaimWith409WhenTicketTypeIsSoldOut()` *(Conflict proof #1)*.
- `shouldRefuseIdempotencyKeyReuseWithDifferentRequestWith409()` *(Conflict proof #2)*.
- `shouldRejectMissingOrBlankIdempotencyKeyWith400()`: Missing header and blank header both return `400` `ApiError` with `fields['Idempotency-Key']`.
- `shouldRejectInvalidClaimBodyWith400()`: Blank `buyerName`, malformed `buyerEmail`, null `ticketTypeId`, malformed JSON -> `400` `ApiError`.
- `shouldReturn404ForMissingOrMismatchedResources()`: Unknown `eventId`, unknown `ticketTypeId`, `ticketTypeId` from another event, unknown `claimId`, or `claimId` from another event -> `404` `ApiError`.
- `shouldPreserveClaimPriceAndNameSnapshotWhenTicketTypeChanges()`: Claim a ticket, update the ticket type's `name` and `price` via `PUT`, then verify `GET /claims/{claimId}` still holds the original `ticketTypeName` and `unitPrice`.
- `shouldTrackMultipleTicketTypesIndependentlyInAvailability()`: Event with two tiers (e.g., Standard capacity `1`, VIP capacity `2`): selling out Standard marks Standard `soldOut == true` while Event `soldOut == false` and VIP `remaining == 2`.

### 5.4 `OpenApiContractTest` (`/v3/api-docs`)
- `shouldExposeExpectedOpenApiPathsAndSchemas()`: `GET /v3/api-docs` -> `200`, verifies OpenAPI version `3.1.0`, all endpoints under `/api/events/**`, and schemas (`EventResponse`, `TicketTypeResponse`, `ClaimRequest`, `ClaimResponse`, `EventAvailabilityResponse`, `TicketTypeAvailability`, `ApiError`).

---

## 6. Test Design Rules
1. **Complete Test Independence:** Every test creates its own isolated event and ticket type(s) and generates unique `Idempotency-Key` UUIDs. No test depends on execution order or mutates seeded events (`1` and `2`).
2. **Given / When / Then Structure:** Every test method is organized into explicit `// Given`, `// When`, and `// Then` sections with Allure `@DisplayName` and `@Feature`/`@Story` metadata.
3. **Contract-Safe Assertions (No Rigid Payload Equality):** Response assertions validate status codes, required headers (`Location`, `Idempotent-Replayed`), and OpenAPI contract fields/types without asserting exact JSON field counts—ensuring upcoming ticket-tier additions do not cause false test failures.

---

## 7. Execution Guide (For Any QA Engineer)

### Prerequisites
- Java 21+ and Maven 3.9+ (or Docker 24+)
- Postman (optional, for exploratory sanity checks)

### 1. Start the Untouched API
```bash
cd se06-frontline-tickets-api
mvn spring-boot:run
```
Confirm readiness: `http://localhost:8080/v3/api-docs` returns `200 OK`.

### 2. Run the REST Assured Suite & Generate Allure Report (Maven)
```bash
cd se07-api-testing
mvn clean test -Dapi.baseUrl=http://localhost:8080
mvn allure:report
```
Open `se07-api-testing/target/site/allure-maven-plugin/index.html` in a browser.

### 3. Run via Docker
```bash
docker build -t frontline-tickets-api-tests .
docker run --rm -e API_BASE_URL=http://host.docker.internal:8080 -v "$(pwd)/se07-api-testing/target/allure-results:/app/target/allure-results" frontline-tickets-api-tests
```

### 4. Companion Exploratory Sanity Checks (Postman — Optional)
1. Import `se07-api-testing/postman/frontline-tickets.postman_collection.json`.
2. Ensure collection variable `baseUrl` is `http://localhost:8080`.
3. Use individual requests for manual exploratory sanity checks alongside the automated REST Assured suite.
