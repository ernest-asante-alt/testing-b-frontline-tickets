# Frontline Tickets — Automated API Testing Suite (`SE07`)

Automated black-box REST Assured + JUnit 5 + Allure test suite, Docker setup, Postman exploratory collection, and GitHub Actions CI pipeline for the **Frontline Tickets: Events & Claims API** (`se06-frontline-tickets-api`).

> **Untouched API Guarantee:** `se06-frontline-tickets-api/` contains the original Spring Boot API without any source-code modifications. All verification runs strictly over HTTP.

---

## Repository Structure

```text
.
├── TESTPLAN.md                          # Test plan, scope, tools, traceability & guarantee proofs
├── README.md                            # This test note, architecture & execution guide
├── Dockerfile                           # Containerizes se07-api-testing (runs mvn test against API_BASE_URL)
├── docker/
│   ├── api.Dockerfile                   # Containerizes the untouched SE06 API for local Compose runs
│   └── docker-compose.yml               # Orchestrates api + api-tests containers together
├── .github/workflows/
│   └── api-tests.yml                    # CI pipeline: boots API, runs Dockerized suite, publishes Allure
├── sample-allure-report/                # Sample generated Allure HTML report from a full 40-test run
├── se06-frontline-tickets-api/          # Untouched SE06 Spring Boot API under test
└── se07-api-testing/                    # Standalone Maven REST Assured + JUnit 5 + Allure project
    ├── pom.xml                          # Pinned dependencies (REST Assured 5.5.5, JUnit 5.11.4, Allure 2.29.1)
    ├── postman/
    │   └── frontline-tickets.postman_collection.json
    └── src/test/
        ├── java/com/frontline/tickets/
        │   ├── base/BaseTest.java
        │   ├── specs/RequestSpecs.java
        │   ├── models/                  # EventPayload, TicketTypePayload, ClaimPayload
        │   ├── utils/TestDataReader.java
        │   └── tests/
        │       ├── events/EventApiTest.java
        │       ├── tickettypes/TicketTypeApiTest.java
        │       ├── claims/TicketClaimApiTest.java
        │       ├── claims/EventAvailabilityApiTest.java
        │       └── contract/OpenApiContractTest.java
        └── resources/
            ├── config/dev.properties
            ├── testdata/{events,ticket-types,claims}.json
            └── allure.properties
```

---

## Test Rationale & Design Decisions

1. **Proving Business-Critical Guarantees (`TicketClaimApiTest`)**
   - **Retry Safety (`TC-CLM-002`, `TC-CLM-003`):** Verifies that retrying `POST /api/events/{eventId}/claims` with the same `Idempotency-Key` and payload returns `200 OK` (with `Idempotent-Replayed: true` and the original `Location` header), preserves the original `id`/`ticketCode`, leaves `/claims` at `1` record, and decrements inventory only once—including when retrying the very last remaining ticket.
   - **Conflict Refusal (`TC-CLM-004`, `TC-CLM-005`):** Verifies that claiming a sold-out ticket type fails with `409 Conflict` (`ApiError` contract) without overselling, and reusing an `Idempotency-Key` with a different `buyerName`, `buyerEmail`, `ticketTypeId`, or `eventId` is refused with `409 Conflict`.
   - **Audit Snapshot Immutability (`TC-CLM-010`):** Confirms that updating a ticket type's name or price via `PUT` never alters `ticketTypeName` or `unitPrice` on previously issued claims.

2. **Forward-Compatible Contract Validation**
   - Future ticket-tier releases will add fields to API responses. Assertions validate required OpenAPI contract fields, types, headers (`Location`, `Idempotent-Replayed`), and `ApiError` shapes (`timestamp`, `status`, `error`, `message`, `fields`) via `JsonPath` matchers—never asserting rigid JSON key counts or raw full-body string equality.

3. **Data-Driven & Completely Independent Tests**
   - Validation and negative cases are driven by external JSON fixtures in `se07-api-testing/src/test/resources/testdata/` via `TestDataReader` and JUnit `@ParameterizedTest`.
   - Every test creates its own isolated event and ticket type(s) with unique UUID `Idempotency-Key` values and cleans up created events in `@AfterEach`, ensuring test order never matters and seeded baseline events remain untouched.

4. **Failure Diagnostics & Stakeholder Reporting**
   - `RequestSpecs` attaches `AllureRestAssured` filters and `.log().ifValidationFails()` so failed requests/responses appear directly in the Allure HTML report and console output.
   - The GitHub Actions workflow runs the containerized suite on every `push` and `pull_request`, fails red on any test failure, and uses `if: always()` to generate and publish `allure-report` and `test-results` artifacts even when a test fails.

---

## How to Run

### Option 1: Docker Compose (Recommended — Zero Local Java/Maven Setup)
Runs both the untouched SE06 API and the containerized REST Assured test suite together:
```bash
docker compose -f docker/docker-compose.yml up --build --abort-on-container-exit --exit-code-from api-tests
docker compose -f docker/docker-compose.yml down
```

### Option 2: Local Maven
1. Start the untouched API in one terminal:
   ```bash
   cd se06-frontline-tickets-api
   mvn spring-boot:run
   ```
2. Run the REST Assured suite and generate the Allure HTML report in a second terminal:
   ```bash
   cd se07-api-testing
   mvn clean test -Dapi.baseUrl=http://localhost:8080
   mvn allure:report
   ```
   Open `se07-api-testing/target/site/allure-maven-plugin/index.html` (or view the committed `sample-allure-report/` via any static HTTP server, e.g. `npx serve sample-allure-report` or `python -m http.server -d sample-allure-report`).

### Option 3: Standalone Docker Image Against Any Running API URL
```bash
docker build -t frontline-tickets-api-tests .
docker run --rm -e API_BASE_URL=http://host.docker.internal:8080 \
  -v "$(pwd)/se07-api-testing/target/allure-results:/app/target/allure-results" \
  frontline-tickets-api-tests
```

### Exploratory Companion (Postman)
Import `se07-api-testing/postman/frontline-tickets.postman_collection.json` into Postman with `baseUrl=http://localhost:8080` for manual exploratory checks.
