# Payments Ledger

An educational Spring Boot 3 / PostgreSQL payments-ledger project. It demonstrates double-entry accounting, idempotent transfer requests, account locking, a transactional outbox, Kafka event consumption, and Prometheus/Grafana monitoring.

> **Not a real banking system.** The demo has no authentication or authorization, and account creation can fund arbitrary opening balances through a platform clearing account. Do not expose it to the public internet or use it to hold or move real money.

## Features

- Every transfer writes a debit and an equal credit in the same PostgreSQL transaction.
- Account balances are updated transactionally and constrained to two decimal places.
- Transfers lock account rows in a deterministic order; account entities also use an optimistic version column.
- `Idempotency-Key` serializes duplicate requests and prevents a key from being reused for a different request.
- A transfer and its outbox event commit together. A scheduled publisher sends outbox events to Kafka; a demo fraud-review consumer deduplicates events.
- Actuator exposes health and Prometheus metrics; a sample Grafana dashboard is provisioned.
- Flyway owns the schema, and Testcontainers tests use a real PostgreSQL instance for concurrency and idempotency behavior.

## Run the full local stack

Requirements: Docker Compose. From this directory:

```sh
docker compose up --build
```

Services:

| Service | URL / details |
| --- | --- |
| API | `http://localhost:8080` |
| Health | `http://localhost:8080/actuator/health` |
| Prometheus metrics | `http://localhost:8080/actuator/prometheus` |
| Prometheus UI | `http://localhost:9090` |
| Grafana | `http://localhost:3000` (local demo login: `admin` / `admin`) |

The Compose defaults are development-only credentials. To override them, copy `.env.example` to `.env` and set your local values before starting the stack. Do not use the example credentials outside a local demo.

Stop the stack with `docker compose down`. Add `-v` only when you intentionally want to delete the local database volume.

## API examples

Create a USD account with a demo opening balance:

```sh
curl -X POST http://localhost:8080/api/accounts \
  -H "Content-Type: application/json" \
  -d '{"ownerReference":"customer-123","name":"Checking","currency":"USD","initialBalance":500.00}'
```

Create a zero-balance account by setting `initialBalance` to `0.00`. Use the returned account IDs for a transfer:

```sh
curl -X POST http://localhost:8080/api/transfers \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: payment-2025-0001" \
  -d '{"sourceAccountId":"SOURCE_UUID","destinationAccountId":"DESTINATION_UUID","amount":25.00,"description":"Invoice 42"}'
```

Send the same request with the same idempotency key to receive the original transfer result without charging twice. Reusing the key with a different request returns a conflict.

Other endpoints:

- `GET /api/accounts?ownerReference=customer-123`
- `GET /api/accounts/{accountId}`
- `GET /api/accounts/{accountId}/entries`
- `GET /api/transfers/{transferId}`

## Run tests

```sh
mvn test
```

`TransferServiceTest` runs without external services. `PaymentLedgerConcurrencyTest` uses Testcontainers and is skipped when Docker is unavailable; with Docker, it verifies concurrent transfers, balanced ledger entries, and simultaneous idempotent retries against PostgreSQL.

## Design notes

- Transfer amounts are positive USD values with up to two fractional digits.
- The seeded platform clearing account represents demo opening funds; it is not a real source of money.
- The Kafka fraud-check consumer is an illustrative event consumer, not a production fraud-detection system.
- The outbox is intentionally at-least-once: consumers must remain idempotent. The demo consumer records event IDs in PostgreSQL.
- Before production use, add authentication/authorization, audit and reconciliation procedures, secrets management, rate limits, operational alerting, and a compliant payment-provider integration.
