# Frontline Tickets — API Test Plan (`SE07`)

**Version:** 1.1  
**Last updated:** 22 Dec 2026  
**Owner:** Ernest Asante (Frontline Tickets QA)  
**Target API:** Frontline Tickets Events & Claims API (`se06-frontline-tickets-api`, v1.0.0)  

---

## 1. Introduction
Frontline Tickets is an events ticketing platform whose Spring Boot REST API manages **Events**, **Ticket Types**, **Retry-Safe Ticket Claims**, **Claim History**, and **Live Availability**. The website relies on this API for every sale, and a previous untested change caused a retried claim to issue duplicate tickets.

This test plan defines an automated, black-box HTTP test suite and exploratory checklist to prove the API satisfies its [OpenAPI 3.1.0 contract](http://localhost:8080/v3/api-docs) and [API Design Note](se06-frontline-tickets-api/DESIGN.md) **without modifying any application source code**.

---

## 2. Scope & Objectives

### In Scope
- All **Events** endpoints (`GET`, `POST`, `PUT`, `DELETE` on `/api/events` and `/api/events/{id}`).
- All **Ticket Types** endpoints (`GET`, `POST`, `PUT`, `DELETE` on `/api/events/{eventId}/ticket-types` and `.../{id}`).
- All **Ticket Claims & Availability** endpoints (`POST` `/claims`, `GET` `/claims`, `GET` `/claims/{claimId}`, `GET` `/availability`).
- **OpenAPI schema verification** (`GET /v3/api-docs`).
- Verification of HTTP status codes, required headers (`Location`, `Idempotent-Replayed`), payload contracts, `ApiError` (`400`, `404`, `409`) error shapes, **retry-safety**, **sold-out conflict refusal**, and **price/name snapshot immutability**.

### Out of Scope
- Modifying `se06-frontline-tickets-api` Java source code or `se06-frontline-tickets-api/pom.xml`.
- Frontend UI, authentication/authorization, rate limiting, and multi-instance database persistence.
- Multi-threaded stress/load benchmarking (functional sequential contract and idempotency guarantees are in scope).

### Definition of Done
- 100% of in-scope endpoints have automated positive, negative, and boundary tests passing in Maven and Docker.
- Both business-critical proofs (retry-safety and sold-out conflict refusal) fail loudly if broken and pass against the baseline API.
- GitHub Actions runs the Dockerized suite on every push, fails red on any failure, and publishes Allure + Surefire reports.

---

## 3. Test Approach & Technique
- **Sole Automated Suite:** **REST Assured + JUnit 5** (Maven) following explicit `given / when / then` structure.
- **Companion Exploratory Tool:** **Postman** collection (`se07-api-testing/postman/frontline-tickets.postman_collection.json`) for manual sanity checks (not executed in CI).
- **Techniques Applied:**
  - **Positive, negative, and boundary testing:** e.g., `capacity = 1`, `price = 0.00`, `capacity = 0`, negative `price`, malformed JSON, non-numeric path IDs.
  - **Data-driven & parameterized testing (`@ParameterizedTest`):** Invalid inputs and conflict variations loaded from JSON files (`src/test/resources/testdata/*.json`) via `TestDataReader` and JUnit `@MethodSource` / `@CsvSource` rather than hardcoded inline literals.
  - **Independent tests:** Each test creates its own isolated event and ticket type(s) with unique `Idempotency-Key` UUIDs and cleans up created events in `@AfterEach` when appropriate, so test order never matters.
  - **Failure diagnostics:** `.log().ifValidationFails()` combined with `AllureRestAssured` prints and attaches full HTTP request/response details whenever an assertion fails.
  - **Forward-compatible assertions:** Tests check required OpenAPI contract fields and headers—never rigid exact JSON key counts or raw full-payload equality—so upcoming ticket-tier field additions will not break unrelated tests.

---

## 4. Endpoints in Scope

| Area | Method | Endpoint | Success Status & Headers | Error Statuses Covered |
| --- | --- | --- | --- | --- |
| **Events** | `GET` | `/api/events` | `200 OK` | — |
| **Events** | `GET` | `/api/events/{id}` | `200 OK` | `400` (non-numeric ID), `404` (unknown ID) |
| **Events** | `POST` | `/api/events` | `201 Created`, `Location` | `400` (blank fields, null `startsAt`, malformed JSON) |
| **Events** | `PUT` | `/api/events/{id}` | `200 OK` | `400` (invalid payload), `404` (unknown ID) |
| **Events** | `DELETE` | `/api/events/{id}` | `204 No Content` | `404` (unknown ID) |
| **Ticket Types** | `GET` | `/api/events/{eventId}/ticket-types` | `200 OK` | `404` (unknown `eventId`) |
| **Ticket Types** | `GET` | `/api/events/{eventId}/ticket-types/{id}` | `200 OK` | `404` (unknown or cross-event ID) |
| **Ticket Types** | `POST` | `/api/events/{eventId}/ticket-types` | `201 Created`, `Location` | `400` (blank name, `price < 0`, `capacity < 1`), `404` (unknown `eventId`) |
| **Ticket Types** | `PUT` | `/api/events/{eventId}/ticket-types/{id}` | `200 OK` | `400` (invalid payload), `404` (unknown or cross-event ID) |
| **Ticket Types** | `DELETE` | `/api/events/{eventId}/ticket-types/{id}` | `204 No Content` | `404` (unknown or cross-event ID) |
| **Claims** | `POST` | `/api/events/{eventId}/claims` | `201 Created` (`Location`) or `200 OK` (`Location`, `Idempotent-Replayed: true`) | `400` (missing/blank `Idempotency-Key`, invalid email, blank `buyerName`, null `ticketTypeId`, malformed JSON), `404` (unknown/cross-event resource), `409` (sold out or key mismatch) |
| **Claims** | `GET` | `/api/events/{eventId}/claims` | `200 OK` (chronological) | `404` (unknown `eventId`) |
| **Claims** | `GET` | `/api/events/{eventId}/claims/{claimId}` | `200 OK` | `404` (unknown or cross-event `claimId`) |
| **Availability** | `GET` | `/api/events/{eventId}/availability` | `200 OK` | `404` (unknown `eventId`) |
| **OpenAPI** | `GET` | `/v3/api-docs` | `200 OK` | — |

---

## 5. Business-Critical Guarantee Proofs (Exact Tests)

### 5.1 Retry-Safety Guarantee (Repeated Claim Creates No Second Ticket)
- **Test Class:** `com.frontline.tickets.tests.claims.TicketClaimApiTest`
- **Tests:**
  - `TC-CLM-002` — `shouldReplayIdenticalClaimWithoutIssuingDuplicateTicket()`
    - **Given:** An isolated event and ticket type with `capacity = 3`, and a unique UUID `Idempotency-Key`.
    - **When:** `POST /api/events/{eventId}/claims` is sent once, then retried with the identical `Idempotency-Key` and payload.
    - **Then:** First response is `201 Created` with `Location`; second response is `200 OK` with `Idempotent-Replayed: true`, identical `Location`, and identical `id`, `ticketCode`, and `claimedAt`; `GET /claims` has **1** record and `GET /availability` shows `totalClaimed == 1`, `remaining == 2`.
  - `TC-CLM-003` — `shouldAllowSafeRetryForLastRemainingTicket()`
    - **Given:** An isolated ticket type with `capacity = 1` already claimed once (`remaining == 0`, `soldOut == true`).
    - **When:** The client retries with the **same** `Idempotency-Key` and payload.
    - **Then:** Returns `200 OK` with `Idempotent-Replayed: true` and the original claim (proving idempotency runs before the capacity check), and `GET /claims` stays at `1` claim.

### 5.2 Conflict Refusal Guarantee (Sold-Out & Key Mismatch Refused with `409`)
- **Test Class:** `com.frontline.tickets.tests.claims.TicketClaimApiTest`
- **Tests:**
  - `TC-CLM-004` — `shouldRefuseClaimWith409WhenTicketTypeIsSoldOut()`
    - **Given:** An isolated ticket type with `capacity = 1` where 1 valid claim has already succeeded.
    - **When:** A second buyer sends `POST /api/events/{eventId}/claims` with a **new** `Idempotency-Key`.
    - **Then:** Returns `409 Conflict` with `ApiError` (`timestamp`, `status == 409`, `error == "Conflict"`, `message` mentioning `"sold out"`, `fields`); `GET /claims` remains `1` and `GET /availability` shows `remaining == 0`, `soldOut == true`.
  - `TC-CLM-005` — `shouldRefuseIdempotencyKeyReuseWithDifferentPayloadWith409(String scenario, ...)` *(parameterized across different buyer name, different email, different ticket type, different event)*
    - **Given:** A successful claim issued with `Idempotency-Key = K`.
    - **When:** Another `POST /claims` reuses `K` with altered request fields or event ID.
    - **Then:** Returns `409 Conflict` with `ApiError` (`status == 409`, `error == "Conflict"`), and no second claim is created.

---

## 6. Traceable Test Cases & Data Mapping

| ID | Class | Scenario Summary | Data Source |
| --- | --- | --- | --- |
| `TC-EVT-001`..`008` | `events.EventApiTest` | List, create (`201` + `Location`), get, update (`PUT`), delete (`204` -> `404`), parameterized `400` validation & malformed JSON, `404` on unknown ID, `400` on non-numeric ID | `testdata/events.json` |
| `TC-TT-001`..`005` | `tickettypes.TicketTypeApiTest` | Create (`201` + `Location`, boundary `price = 0.00`, `capacity = 1`), list, get, update, delete (`204` -> `404`), cross-event `404` isolation, parameterized `400` validation (`capacity = 0`, negative price, blank name), `404` on unknown event | `testdata/ticket-types.json` |
| `TC-CLM-001`..`010` | `claims.TicketClaimApiTest` | Claim (`201` + `Location` + `FLT-...` code), retry replay (`200` + `Idempotent-Replayed`), last-ticket retry, sold-out `409`, parameterized key-mismatch `409`, missing/blank `Idempotency-Key` `400`, parameterized invalid `ClaimRequest` `400`, missing/cross-event `404`, chronological `GET /claims`, `GET /claims/{id}`, snapshot immutability after `PUT /ticket-types` | `testdata/claims.json` |
| `TC-AVL-001`..`003` | `claims.EventAvailabilityApiTest` | Initial availability totals, independent per-tier `soldOut` tracking when one tier sells out and another has capacity, `404` on unknown event | `testdata/claims.json` |
| `TC-SPEC-001` | `contract.OpenApiContractTest` | `GET /v3/api-docs` verifies OpenAPI `3.1.0`, paths, and schemas (`EventResponse`, `TicketTypeResponse`, `ClaimRequest`, `ClaimResponse`, `EventAvailabilityResponse`, `ApiError`) | Live `/v3/api-docs` |

---

## 7. Environment, Project Structure & Tools

### Environment & Configuration
- `se07-api-testing/src/test/resources/config/dev.properties` provides default `api.baseUrl=http://localhost:8080`.
- Overridable without code changes via `-Dapi.baseUrl=...` (Maven) or `API_BASE_URL=...` (Docker / CI).

### Suite Layout (`se07-api-testing/`)
```text
se07-api-testing/
├── pom.xml                                  # Pinned REST Assured, JUnit 5, Allure, Jackson, Surefire
├── postman/
│   └── frontline-tickets.postman_collection.json
└── src/test/
    ├── java/com/frontline/tickets/
    │   ├── base/BaseTest.java               # Config resolution, isolated setup/cleanup helpers
    │   ├── specs/RequestSpecs.java          # Reusable RequestSpecification, Allure filter, log-on-fail, ApiError assertions
    │   ├── models/                          # Request payload records (EventPayload, TicketTypePayload, ClaimPayload)
    │   ├── utils/TestDataReader.java        # Loads JSON test fixtures from resources/testdata/
    │   └── tests/
    │       ├── events/EventApiTest.java
    │       ├── tickettypes/TicketTypeApiTest.java
    │       ├── claims/TicketClaimApiTest.java
    │       ├── claims/EventAvailabilityApiTest.java
    │       └── contract/OpenApiContractTest.java
    └── resources/
        ├── testdata/{events,ticket-types,claims}.json
        ├── config/dev.properties
        └── allure.properties
```

---

## 8. Deliverables & Execution Guide

### Deliverables
1. `TESTPLAN.md` (this test plan, committed prior to test implementation).
2. `se07-api-testing/` (Maven REST Assured + JUnit 5 suite with external JSON data).
3. `se07-api-testing/postman/frontline-tickets.postman_collection.json` (companion exploratory collection).
4. `Dockerfile` & `docker/docker-compose.yml` (containerized test suite and API + test orchestration).
5. `.github/workflows/api-tests.yml` (runs on every push, fails red on test failure, uploads Allure + Surefire artifacts).
6. `sample-allure-report/` & `README.md` (committed sample Allure HTML report and sign-off rationale).

### How to Run
1. **Start untouched API:**
   ```bash
   cd se06-frontline-tickets-api
   mvn spring-boot:run
   ```
2. **Run REST Assured suite & generate Allure report:**
   ```bash
   cd se07-api-testing
   mvn clean test -Dapi.baseUrl=http://localhost:8080
   mvn allure:report
   ```
   Open `se07-api-testing/target/site/allure-maven-plugin/index.html`.
3. **Run via Docker:**
   ```bash
   docker build -t frontline-tickets-api-tests .
   docker run --rm -e API_BASE_URL=http://host.docker.internal:8080 -v "$(pwd)/se07-api-testing/target/allure-results:/app/target/allure-results" frontline-tickets-api-tests
   ```
   *(Or run both containers together via `docker compose -f docker/docker-compose.yml up --abort-on-container-exit --exit-code-from api-tests`.)*
