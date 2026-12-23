# Frontline Tickets — Automated API Testing Suite

Automated black-box REST Assured, JUnit 5, and Allure test suite with Docker containerization, a companion Postman collection, and a GitHub Actions CI pipeline for the **Frontline Tickets: Events & Claims API** (`se06-frontline-tickets-api`).

`se06-frontline-tickets-api/` contains the unmodified Spring Boot API under test; all verification runs strictly over HTTP.

---

## Repository Structure

```text
.
├── TESTPLAN.md                          # Test scope, endpoints, traceability, and guarantee proofs
├── README.md                            # Architecture, test rationale, and execution guide
├── Dockerfile                           # Containerizes se07-api-testing
├── docker/
│   ├── api.Dockerfile                   # Containerizes the Frontline Tickets API
│   └── docker-compose.yml               # Orchestrates api and api-tests containers
├── .github/workflows/
│   └── api-tests.yml                    # Runs the containerized suite on every push/PR and publishes Allure
├── allure-report/                       # Generated Allure HTML report (40/40 passing)
├── se06-frontline-tickets-api/          # Frontline Tickets Spring Boot API under test
└── se07-api-testing/                    # Standalone Maven REST Assured + JUnit 5 + Allure suite
    ├── pom.xml                          # Pinned dependency and plugin versions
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

## Test Rationale & Design

1. **Business-Critical Guarantees (`TicketClaimApiTest`)**
   - **Retry Safety (`TC-CLM-002`, `TC-CLM-003`):** Verifies that retrying `POST /api/events/{eventId}/claims` with the same `Idempotency-Key` and payload returns `200 OK` (`Idempotent-Replayed: true` and original `Location` header), preserves the original `id` and `ticketCode`, leaves `/claims` at `1` record, and decrements remaining inventory once—including when retrying the last available ticket.
   - **Conflict Refusal (`TC-CLM-004`, `TC-CLM-005`):** Verifies that claiming a sold-out ticket type returns `409 Conflict` (`ApiError`) without overselling, and reusing an `Idempotency-Key` with a different `buyerName`, `buyerEmail`, `ticketTypeId`, or `eventId` returns `409 Conflict`.
   - **Snapshot Immutability (`TC-CLM-010`):** Verifies that updating a ticket type's name or price via `PUT` does not alter `ticketTypeName` or `unitPrice` on previously issued claims.

2. **Forward-Compatible Contract Validation**
   - Assertions validate required OpenAPI fields, types, headers (`Location`, `Idempotent-Replayed`), and `ApiError` contracts (`timestamp`, `status`, `error`, `message`, `fields`) via `JsonPath` matchers without enforcing rigid JSON key counts or full-body string equality, so upcoming ticket-tier fields do not break unrelated tests.

3. **Data-Driven & Independent Execution**
   - Validation and negative inputs are externalized in `se07-api-testing/src/test/resources/testdata/` via `TestDataReader` and JUnit `@ParameterizedTest`.
   - Each test provisions its own isolated event and ticket type(s) with unique UUID `Idempotency-Key` values and cleans up created events in `@AfterEach`.

4. **Failure Diagnostics & CI Reporting**
   - `RequestSpecs` registers `AllureRestAssured` and `.log().ifValidationFails()` to capture failing HTTP requests and responses directly in Allure reports and console logs.
   - `.github/workflows/api-tests.yml` runs on every `push` and `pull_request`, fails the build on any test failure, and publishes `allure-report` and `test-results` artifacts.

---

## Execution Guide

### Docker Compose
Runs both the API and the containerized REST Assured suite:
```bash
docker compose -f docker/docker-compose.yml up --build --abort-on-container-exit --exit-code-from api-tests
docker compose -f docker/docker-compose.yml down
```

### Local Maven
1. Start the API:
   ```bash
   cd se06-frontline-tickets-api
   mvn spring-boot:run
   ```
2. Run the test suite and generate the Allure report:
   ```bash
   cd se07-api-testing
   mvn clean test -Dapi.baseUrl=http://localhost:8080
   mvn allure:report
   ```
   Serve the generated report with `mvn -f se07-api-testing/pom.xml allure:serve` or inspect `allure-report/` via a local static server (`python -m http.server -d allure-report`).

### Standalone Docker Image
```bash
docker build -t frontline-tickets-api-tests .
docker run --rm -e API_BASE_URL=http://host.docker.internal:8080 \
  -v "$(pwd)/se07-api-testing/target/allure-results:/app/target/allure-results" \
  frontline-tickets-api-tests
```

### Postman Collection
Import `se07-api-testing/postman/frontline-tickets.postman_collection.json` with `baseUrl=http://localhost:8080` for manual exploratory checks.
