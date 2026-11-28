# Fixed Deposit Creation Service with Safe Retries

A stateless Spring Boot 3 service that opens Fixed Deposits (FDs) through an external bank HTTP API safely—preventing duplicate deposits on retries, recovering outcomes on read timeouts without guessing, masking sensitive account numbers in responses and logs, and protecting downstream calls with a circuit breaker.

## Architecture

- **Layers**: `DepositController` → `DepositService` → `BankConnector` → `BankHttpClient` (`RestClient`) → HTTP calls to `/fake-bank`.
- **Fake Bank (`com.novio.fd.fakebank`)**: Isolated inside its own package and invoked strictly over HTTP (`RestClient` with configurable connect/read timeouts).
- **Stateless Design**: No database is used. Deterministic `transactionRef` values (`"FD"` + first 18 hex characters of `UUID.nameUUIDFromBytes((X-Client-Id + ":" + Idempotency-Key))`) allow the service to treat the bank as the sole source of truth.
- **Resilience**:
  - **2s read timeout** on bank HTTP calls (configured via `bank.read-timeout`).
  - **Create calls (`POST /fake-bank/fd`) are never automatically retried**; read timeouts return `202 Accepted` (`PENDING`) with the `transactionRef`.
  - **Status reads (`GET /fake-bank/transactions/{transactionRef}`)** are retried once on connection failures via Resilience4j `Retry`.
  - **Circuit breaker (`bankApi`)** opens for 30 seconds after 5 consecutive failed bank calls (`503` or timeout) and immediately returns `503 BANK_UNAVAILABLE` (`SOFT`).
  - **Actuator**: Circuit breaker state is exposed at `GET /actuator/circuitbreakers` and `GET /actuator/health`.

## How to Run

### Prerequisites
- Java 17+
- Maven 3.9+

### Run Tests
```bash
mvn test
```

### Start the Application
```bash
mvn spring-boot:run
```
The service starts on `http://localhost:8080`.

## Sample `curl` Calls (Scenarios 1, 4, and 5)

### Scenario 1: Valid request (`amount: 25000`) -> `200 OK` (`SUCCESS`)
```bash
curl -i -X POST http://localhost:8080/v1/deposits \
  -H "Content-Type: application/json" \
  -H "X-Client-Id: novio" \
  -H "Idempotency-Key: req-success-001" \
  -d '{
    "customerRef": "CUST-1001",
    "sourceAccount": "501234567890",
    "amount": 25000,
    "tenureMonths": 12
  }'
```

### Scenario 4: Slow bank (`amount: 999`) -> `202 Accepted` (`PENDING`)
The bank records the FD as `SUCCESS` first and then sleeps 5 seconds, exceeding the 2-second read timeout:
```bash
curl -i -X POST http://localhost:8080/v1/deposits \
  -H "Content-Type: application/json" \
  -H "X-Client-Id: novio" \
  -H "Idempotency-Key: req-slow-001" \
  -d '{
    "customerRef": "CUST-1001",
    "sourceAccount": "501234567890",
    "amount": 999,
    "tenureMonths": 12
  }'
```

### Scenario 5: Retry of Scenario 4 with the same `Idempotency-Key` -> `200 OK` (`SUCCESS`)
The service checks the bank's status API first using the deterministic `transactionRef`, finds the recorded `SUCCESS`, and returns it without calling `POST /fake-bank/fd` again:
```bash
curl -i -X POST http://localhost:8080/v1/deposits \
  -H "Content-Type: application/json" \
  -H "X-Client-Id: novio" \
  -H "Idempotency-Key: req-slow-001" \
  -d '{
    "customerRef": "CUST-1001",
    "sourceAccount": "501234567890",
    "amount": 999,
    "tenureMonths": 12
  }'
```

You can also poll the status endpoint directly with the `transactionRef` returned in Scenario 4:
```bash
curl -i http://localhost:8080/v1/deposits/<transactionRef>
```

And check the circuit breaker state via Actuator:
```bash
curl -s http://localhost:8080/actuator/circuitbreakers
```

## Concurrency Note: What if two requests with the same key arrive at exactly the same time?

Because this service is stateless and stores nothing locally, two concurrent requests with the same `(X-Client-Id, Idempotency-Key)` arriving at the exact same instant can both call `GET /fake-bank/transactions/{transactionRef}` before either has written to the bank, receive `404 NOT_FOUND`, and both send `POST /fake-bank/fd` with the same `transactionRef`.

1. **No duplicate FD is opened**: Because `transactionRef` is deterministic and the bank enforces uniqueness on `transactionRef` atomically (`putIfAbsent` / unique constraint), the first request to reach the bank opens the FD and the second receives `409 Conflict` (`DUPLICATE_TRANSACTION`) without opening a second FD.
2. **Handling the `409` in our service**: When `BankConnector.createFd` receives `409`, `DepositService` queries `GET /fake-bank/transactions/{transactionRef}` once to return the winning request's `200` result (`SUCCESS` or `FAILED`), or returns `202 PENDING` if the result cannot yet be retrieved so the caller can poll safely.
3. **Production scaling option**: If reducing redundant bank `POST` calls under heavy concurrent retries is desired, one could add in-JVM request coalescing (single-flight per `transactionRef`) or an external distributed lock/cache (e.g., Redis), while still relying on the bank's `transactionRef` uniqueness as the authoritative safety guarantee.

## Assumptions

- **Deterministic `transactionRef`**: Generated with JDK `UUID.nameUUIDFromBytes((X-Client-Id + ":" + Idempotency-Key).getBytes(UTF_8))` (UUID v3), taking `"FD"` + the first 18 hex characters without dashes (20 characters total).
- **Circuit breaker & `404` status checks**: A `404 NOT_FOUND` from `GET /fake-bank/transactions/{ref}` is a normal "does not exist yet" signal, not a bank failure or health recovery, so it neither increments the failure streak nor resets consecutive failures when checking before a failing `POST /fake-bank/fd`.
- **`GET /v1/deposits/{transactionRef}` masking**: Since the service stores no request state and the bank's status response does not include `sourceAccount`, `maskedSourceAccount` is `null` on standalone `GET /v1/deposits/{transactionRef}` responses (and populated as `XXXXXXXX7890` on all `POST /v1/deposits` outcomes).
- **Error response consistency**: Validation (`400`, `HARD`), unknown reference (`404`, `HARD`), and bank unavailability (`503`, `SOFT`) all return the unified `ApiErrorResponse` schema.
