# Digital Wallet & Payments Service

A Spring Boot 3 / Java 17 backend for a digital wallet. Customers hold wallets, send money to each
other, and pay in by **UPI, card or wallet**. Every balance change goes through a **double-entry
ledger** in one ACID transaction, so money is never created, lost, or moved twice — even when
requests are retried, run concurrently, or fail halfway.

| | |
|---|---|
| **Design docs** | [High-level design](docs/HLD.md) · [Low-level design](docs/LLD.md) · [Design Q&A](docs/DESIGN-QA.md) |
| **Stack** | Java 17, Spring Boot 3.5, Spring Data JPA, MySQL 8.4 (H2 in tests), Redis 7.4, Flyway, Micrometer, springdoc |
| **Tests** | 102 tests, 91 % line coverage, no Docker needed |
| **Measured** | ~2,800–4,100 transfers/s warm, p99 48–86 ms, on one laptop instance ([details](load-test/RESULTS.md)) |

## What it does

- **Double-entry ledger** — each transfer or payment writes one debit and one credit in the same
  database transaction; the sum of all entries is always zero, and a reconciliation endpoint proves it.
- **No negative balances, no lost updates** — balances are guarded by optimistic locking (`@Version`)
  with jittered retries, escalating to `SELECT … FOR UPDATE` for hot wallets; a database `CHECK`
  constraint backs up the domain rule.
- **Idempotency keys** — `POST /transfers` and `POST /payments` require an `Idempotency-Key`; a retry
  replays the original response and never charges twice. The key store is an interface (JPA now;
  DynamoDB planned), and a unique ledger reference is the backstop.
- **UPI, card and wallet payments via Strategy + Factory** — one class per method; the factory fails
  at startup if a method has no strategy. External calls happen outside database transactions.
- **Card vault with envelope encryption** — AES-256-GCM with a fresh data key per card, wrapped by a
  master key behind a KMS-shaped interface; the CVV is never stored.
- **Per-user rate limiting** — token bucket in Redis, updated atomically by a Lua script; in-memory
  version for tests. `429` with `Retry-After`; fails open if Redis is down.
- **Async events with a transactional outbox** — events are written in the same transaction as the
  money movement and published by a relay (log publisher now; SNS → SQS → Lambda planned).
- **Read-replica routing** — read-only transactions (statements) go to a replica; the money path
  always uses the primary.

## Architecture

```mermaid
flowchart LR
    client(["Client"]) --> gw["API Gateway<br/>JWT, throttling"]
    gw --> app
    subgraph app["wallet-service (stateless, scales horizontally)"]
        rl["Rate limiter"] --> api["REST API"]
        api --> idem["Idempotency"]
        idem --> svc["Transfers and payments<br/>(Strategy + Factory)"]
        svc --> ledger["Double-entry ledger"]
        relay["Outbox relay"]
    end
    rl --> redis[("Redis<br/>token buckets")]
    idem --> keys[("Idempotency keys<br/>MySQL now, DynamoDB planned")]
    ledger -->|"ACID, money path"| primary[("MySQL primary")]
    api -->|"statements"| replica[("Read replica")]
    relay --> primary
    relay --> bus["Event publisher<br/>log now, SNS planned"]
    bus -.-> lambda["SQS + Lambda alerts<br/>(planned)"]
    svc --> psp["UPI / card gateways<br/>(simulated)"]
```

The target AWS deployment (API Gateway, ALB, EC2 Auto Scaling in a private VPC, RDS Multi-AZ with a
read replica, ElastiCache, DynamoDB, SNS/SQS/Lambda, KMS, IAM, CloudWatch) is drawn and explained in
the [HLD](docs/HLD.md#4-architecture); what is built versus designed is listed [below](#status).

## Measured results

**Correctness under concurrency** (from the test suite):

| Test | Result |
|---|---|
| 100 parallel transfers among 10 wallets, 32 threads | ~200 optimistic-lock conflicts retried, **0 lost updates**: every balance matches an independent calculation, total unchanged, ledger balanced |
| 100 parallel ₹1 debits from a wallet holding ₹50 | exactly **50 succeed, 50 `INSUFFICIENT_FUNDS`**, final balance ₹0.00, never negative |
| 20 copies of one request at the same instant (same `Idempotency-Key`) | money moved **exactly once**; the others got the replay or `409` |

**Load test** — single instance, H2 in-memory, client and server on one 12-CPU laptop
([method and all runs](load-test/RESULTS.md)):

| Run | Throughput | p50 | p95 | p99 |
|---|---|---|---|---|
| Warm JVM, 500 wallets, 50,000 transfers | 2,975 transfers/s | 5.7 ms | 37.4 ms | 85.7 ms |
| Best warm run (previous build) | 4,107 transfers/s | 4.7 ms | 25.7 ms | 47.9 ms |
| Cold JVM, first 20,000 transfers | 1,107 transfers/s | 13.7 ms | 107.2 ms | 186.2 ms |

Every run: all `201`, 1,000 of 1,000 retries replayed without moving money, total money unchanged,
ledger balanced. These are not RDS numbers: a networked MySQL adds round trips per transfer.

## Run it

Requirements: JDK 17. Maven is optional (`./mvnw` downloads it).

### Without any infrastructure (H2 + in-memory rate limiter)

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

### With MySQL and Redis (Docker)

```bash
docker compose up -d          # MySQL 8.4 and Redis 7.4
./mvnw spring-boot:run        # default profile; Flyway creates the schema
```

Then open **http://localhost:8080/swagger-ui.html**.

### Try it

`X-User-Id` stands in for the JWT that API Gateway validates in production.

```bash
# 1. Two customers (ids 1 and 2 on a fresh database) and their wallets
curl -s -X POST localhost:8080/api/v1/customers -H 'Content-Type: application/json' \
     -d '{"fullName":"Alice","email":"alice@example.com"}'
curl -s -X POST localhost:8080/api/v1/customers -H 'Content-Type: application/json' \
     -d '{"fullName":"Bob","email":"bob@example.com"}'
curl -s -X POST localhost:8080/api/v1/wallets -H 'X-User-Id: 1' -H 'Content-Type: application/json' -d '{"currency":"INR"}'
curl -s -X POST localhost:8080/api/v1/wallets -H 'X-User-Id: 2' -H 'Content-Type: application/json' -d '{"currency":"INR"}'

# 2. Top up Alice's wallet by UPI (use upiId failure@okbank to see a decline)
curl -s -X POST localhost:8080/api/v1/payments -H 'X-User-Id: 1' -H 'Idempotency-Key: topup-1' \
     -H 'Content-Type: application/json' \
     -d '{"method":"UPI","amount":500.00,"currency":"INR","destinationWalletId":4,"upiId":"alice@okbank"}'

# 3. Send Bob 120.50 — run it twice: the second call is replayed (Idempotent-Replayed: true)
curl -si -X POST localhost:8080/api/v1/transfers -H 'X-User-Id: 1' -H 'Idempotency-Key: dinner-1' \
     -H 'Content-Type: application/json' \
     -d '{"fromWalletId":4,"toWalletId":5,"amount":120.50,"currency":"INR","note":"dinner"}'

# 4. Statement and reconciliation
curl -s localhost:8080/api/v1/wallets/4/statement -H 'X-User-Id: 1'
curl -s localhost:8080/api/v1/admin/ledger/integrity
```

Wallet ids start at 4 because ids 1–3 are the seeded settlement accounts. Cards: save
`4242424242424242` with `POST /api/v1/cards` (approved) or `4000000000000002` (declined), then pay
with `{"method":"CARD","cardId":…,"cvv":"123",…}`.

## Tests

```bash
./mvnw test        # 102 tests; coverage report in target/site/jacoco/index.html
```

No Docker or external services: JPA tests use H2 in MySQL mode with the real Flyway migrations, and
the Redis rate limiter's Lua script runs against [jedis-mock](https://github.com/fppt/jedis-mock), a
Redis server written in Java. What each test class proves: [LLD §15](docs/LLD.md#15-testing-strategy).

## Load test

JDK only, no JMeter or k6:

```bash
./mvnw -DskipTests package
java -jar target/wallet-service.jar --spring.profiles.active=local \
     --wallet.rate-limit.capacity=1000000 --wallet.rate-limit.refill-per-second=1000000
java load-test/LoadTest.java http://localhost:8080 500 50000 32   # wallets, transfers, clients
```

## Project layout

```
src/main/java/com/ashadkhan/wallet/
  ledger/        accounts, double-entry postings, reconciliation  (the only code that changes balances)
  transfer/      P2P transfers                payment/     UPI / card / wallet strategies + factory
  card/          card vault                   crypto/      envelope encryption
  idempotency/   Idempotency-Key handling     ratelimit/   token bucket (Redis Lua / in-memory)
  outbox/        transactional outbox + relay wallet/      balance and statements
  customer/      sign-up                      common/ config/  errors, retry executor, replica routing
src/main/resources/db/migration/   Flyway schema (V1–V4)
src/main/resources/ratelimit/      token_bucket.lua
load-test/                         LoadTest.java and RESULTS.md
docs/                              HLD.md, LLD.md, DESIGN-QA.md
```

## Status

| Area | Status |
|---|---|
| Wallets, transfers, balance, statements; double-entry ledger; optimistic locking + escalation; indexes | Implemented and tested |
| Idempotency keys (JPA store), UPI/card/wallet payments (Strategy/Factory), card vault encryption | Implemented and tested |
| Redis token-bucket rate limiter, transactional outbox + relay, read-replica routing, metrics | Implemented and tested |
| DynamoDB idempotency adapter, SNS publisher, KMS key provider, Lambda alert consumer | Designed (interfaces in place), not built |
| AWS deployment: VPC, API Gateway, ALB, EC2 Auto Scaling, RDS Multi-AZ + replica, ElastiCache, IAM, CloudWatch alarms | Designed ([HLD](docs/HLD.md)), not deployed |
| Real UPI PSP / card acquirer, payment reconciliation job, settlement-account sharding | Future work |

## Troubleshooting

On some Windows setups Redis/Netty or `java.net.http` fail with *"Unable to establish loopback
connection"*: the JDK cannot create its Unix-domain socket in `%TEMP%`. Add
`-Djdk.net.unixdomain.tmpdir=<a short writable folder>` (the Maven build already does this for tests).
