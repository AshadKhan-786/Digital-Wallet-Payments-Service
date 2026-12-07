# Digital Wallet & Payments Service

[![CI/CD](https://github.com/AshadKhan-786/Digital-Wallet-Payments-Service/actions/workflows/ci.yml/badge.svg)](https://github.com/AshadKhan-786/Digital-Wallet-Payments-Service/actions/workflows/ci.yml)

A Spring Boot 3 / Java 17 backend for a digital wallet. Customers hold wallets, send money to each
other, and pay in by **UPI, card or wallet**. Every balance change goes through a **double-entry
ledger** in one ACID transaction, so money is never created, lost, or moved twice — even when
requests are retried, run concurrently, or fail halfway. An **AI payments-ops agent** (an MCP
server) helps operations investigate failed and duplicate payments; it can request a refund, but only
a human can approve one.

| | |
|---|---|
| **Stack** | Java 17, Spring Boot 3.5, Spring Data JPA, MySQL 8.4 (H2 in tests), Redis 7.4, Flyway, Micrometer, springdoc, Spring AI MCP server, Docker, GitHub Actions |
| **Tests** | 154 service tests (93 % line coverage) + 24 alert-Lambda tests, run by GitHub Actions on every push; no Docker or AWS account needed |
| **Measured** | ~2,800–4,100 transfers/s warm, p99 48–86 ms, on one laptop instance ([details](load-test/RESULTS.md)) |

## What it does

- **Double-entry ledger** — each transfer or payment writes one debit and one credit in the same
  database transaction; the sum of all entries is always zero, and a reconciliation endpoint proves it.
- **No negative balances, no lost updates** — balances are guarded by optimistic locking (`@Version`)
  with jittered retries, escalating to `SELECT … FOR UPDATE` for hot wallets; a database `CHECK`
  constraint backs up the domain rule.
- **Idempotency keys** — `POST /transfers` and `POST /payments` require an `Idempotency-Key`; a retry
  replays the original response and never charges twice. The key store is an interface with a JPA
  implementation and a DynamoDB one (conditional writes, TTL); a unique ledger reference is the backstop.
- **UPI, card and wallet payments via Strategy + Factory** — one class per method; the factory fails
  at startup if a method has no strategy. External calls happen outside database transactions.
- **Card vault with envelope encryption** — AES-256-GCM with a fresh data key per card, wrapped by a
  master key in AWS KMS (`GenerateDataKey` / `Decrypt`) or, locally, a development key; the CVV is
  never stored.
- **Per-user rate limiting** — token bucket in Redis, updated atomically by a Lua script; in-memory
  version for tests. `429` with `Retry-After`; fails open if Redis is down.
- **Async events with a transactional outbox** — events are written in the same transaction as the
  money movement and published by a relay to SNS (a log publisher locally). An SQS-triggered Lambda
  ([`alert-lambda/`](alert-lambda/README.md)) turns them into **receipts** (every transfer, payment
  and refund) and **alerts** (large transfer, low balance, reversal needed), dropping duplicate event ids.
- **Refunds with a human in the loop** — a refund is first a request (`PENDING_APPROVAL`, no money
  moves); a *different* operator approves it (segregation of duties), and one transaction then posts a
  `REFUND` to the ledger, updates the payment's refunded total under its version check (so concurrent
  approvals can never refund more than was paid), and writes the receipt event. Requests and
  decisions, refused ones included, go to an append-only **audit log**.
- **AI payments-ops agent over MCP** — the service is also a [Model Context Protocol](https://modelcontextprotocol.io)
  server (`/mcp`, streamable HTTP, Spring AI). An LLM client gets ledger tools
  (balance, history, payments, duplicate detection) and `request_refund`, plus a prompt that
  investigates a customer complaint and drafts a reply. The agent has no tool that moves money, and
  every tool call is audit-logged. Details [below](#payments-ops-agent-mcp).
- **Read-replica routing** — read-only transactions (statements) go to a replica; the money path
  always uses the primary.
- **Containerized, with CI/CD** — multi-stage `Dockerfile` (layered jar, JRE-only runtime, non-root
  user); `docker compose up` runs the service with MySQL and Redis. GitHub Actions builds and tests
  the service and the Lambda on every push and pull request, builds the image, and on `main`
  publishes it to GitHub Container Registry.
- **AWS adapters switched by configuration** — DynamoDB, SNS and KMS implementations (AWS SDK for
  Java v2) behind the same interfaces as the local ones; `--spring.profiles.active=aws` turns them
  on. Tested without an AWS account (mocked clients, plus real SDK calls to a local HTTP stub); not
  deployed.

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
    idem --> keys[("Idempotency keys<br/>MySQL or DynamoDB")]
    ledger -->|"ACID, money path"| primary[("MySQL primary")]
    api -->|"statements"| replica[("Read replica")]
    relay --> primary
    relay --> bus["Event publisher<br/>SNS (log locally)"]
    bus -.-> lambda["SQS + Lambda<br/>receipts and alerts<br/>(alert-lambda/)"]
    svc --> psp["UPI / card gateways<br/>(simulated)"]
    llm(["LLM client<br/>(any MCP client)"]) -->|"MCP /mcp"| ops["Payments-ops tools<br/>(read + request refund)"]
    ops --> app
    operator(["Operator"]) -->|"approve / reject"| refunds["Refunds + audit log"]
    refunds --> ledger
```

The target AWS deployment (API Gateway, ALB, EC2 Auto Scaling in a private VPC, RDS Multi-AZ with a
read replica, ElastiCache, DynamoDB, SNS/SQS/Lambda, KMS, IAM, CloudWatch) is designed but not
deployed; what is built versus designed is listed [below](#status).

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

### Everything in Docker

```bash
docker compose up -d --build  # wallet-service (built from the Dockerfile), MySQL 8.4 and Redis 7.4
```

Or pull the image CI publishes: `docker pull ghcr.io/ashadkhan-786/digital-wallet-payments-service:latest`.

### MySQL and Redis in Docker, the service from source

```bash
docker compose up -d mysql redis
./mvnw spring-boot:run        # default profile; Flyway creates the schema
```

Then open **http://localhost:8080/swagger-ui.html**.

### With the AWS adapters (needs an AWS account; not run here)

```bash
export WALLET_EVENTS_TOPIC_ARN=arn:aws:sns:ap-south-1:<account>:wallet-events
export WALLET_KMS_KEY_ID=alias/wallet-card-vault          # region and credentials: the SDK's default chain
./mvnw spring-boot:run -Dspring-boot.run.profiles=local,aws  # H2 + DynamoDB keys, SNS events, KMS data keys
```

The DynamoDB table `wallet-idempotency-keys` needs partition key `pk` (String) and TTL on
`expiresAt`. The service's IAM role needs `dynamodb:PutItem`, `GetItem`, `UpdateItem` and `DeleteItem`
on that table, `sns:Publish` on the topic, and `kms:GenerateDataKey` and `kms:Decrypt` on the key.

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

# 5. Refund 100 of the top-up: one operator requests, a different one approves
curl -s -X POST localhost:8080/api/v1/admin/refunds -H 'X-Operator-Id: ravi' -H 'Content-Type: application/json' \
     -d '{"paymentId":1,"amount":100.00,"reason":"customer charged twice"}'
curl -s -X POST localhost:8080/api/v1/admin/refunds/1/approve -H 'X-Operator-Id: priya'
curl -s 'localhost:8080/api/v1/admin/audit-log?target=refund:1'
```

Wallet ids start at 4 because ids 1–3 are the seeded settlement accounts. Cards: save
`4242424242424242` with `POST /api/v1/cards` (approved) or `4000000000000002` (declined), then pay
with `{"method":"CARD","cardId":…,"cvv":"123",…}`.

## Payments-ops agent (MCP)

The service doubles as an MCP server at `http://localhost:8080/mcp` (streamable HTTP), built with
Spring AI's MCP server starter. Point any MCP client that supports streamable HTTP at that URL. To
try the tools by hand, open the MCP Inspector, choose **Streamable HTTP** and enter the URL:

```bash
npx @modelcontextprotocol/inspector
```

**Tools** (`opsagent/PaymentsOpsTools`):

| Tool | What it does |
|---|---|
| `get_wallet_balance` | Balance and status of a wallet |
| `get_transaction_history` | Latest ledger entries of a wallet, with direction and balance after |
| `get_payment` | One payment in full, what its status means, and its refunds |
| `find_payments` | A customer's recent payments, optionally only `FAILED` / `PENDING` / `SUCCEEDED` |
| `find_possible_duplicate_payments` | Same wallet, method, instrument and amount, minutes apart, each with a new Idempotency-Key |
| `request_refund` | Creates a refund request in `PENDING_APPROVAL`; **moves no money** |

**Prompt** `investigate_payment_complaint(customerId, complaint)`: the playbook. The model runs the
investigation with the tools, requests a refund only when the evidence supports it, then writes an
internal note for the approving operator and a draft reply to the customer that never claims the
money is back before approval. The complaint is passed as data, not as instructions.

**Guardrails.** The agent can read and request; it cannot approve, reject or post anything. An
operator works the queue at `GET /api/v1/admin/refunds?status=PENDING_APPROVAL` and approves or
rejects with `X-Operator-Id`; the requester can never approve its own request. Every tool call (with
its arguments and outcome) and every refund decision is in `GET /api/v1/admin/audit-log`. Results
carry masked instruments only. Like `/api/v1/admin/**`, `/mcp` belongs on the internal network.

## Tests

```bash
./mvnw verify                       # 154 tests; coverage report in target/site/jacoco/index.html
./mvnw -f alert-lambda/pom.xml test  # 24 tests for the alert Lambda
```

CI (`.github/workflows/ci.yml`) runs both on every push and pull request, then builds the Docker image.

The MCP server is tested end to end: `PaymentsOpsMcpServerTest` starts the service on a random port
and drives it with the MCP Java SDK's client (initialize, list and call tools, get the prompt).
Refunds are tested for segregation of duties, over-refund, insufficient funds at approval, and two
operators approving the same refund at the same moment (exactly one succeeds, money moves once).

No Docker or external services: JPA tests use H2 in MySQL mode with the real Flyway migrations, and
the Redis rate limiter's Lua script runs against [jedis-mock](https://github.com/fppt/jedis-mock), a
Redis server written in Java. No AWS account either: the DynamoDB, SNS and KMS adapters are tested
against mocked SDK clients, and also through the real SDK against a local HTTP stub that checks the
wire format and error parsing.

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
  refund/        refund requests, approval, ledger reversal   audit/  append-only audit log
  opsagent/      payments-ops agent: MCP tools, prompt, duplicate-payment detection
src/main/resources/db/migration/   Flyway schema (V1–V5)
src/main/resources/ratelimit/      token_bucket.lua
alert-lambda/                      SQS-triggered Lambda: alerts from wallet events (separate Maven project)
load-test/                         LoadTest.java and RESULTS.md
Dockerfile, docker-compose.yml     container image; the service with MySQL and Redis
.github/workflows/ci.yml           CI/CD: build, test, image, publish to GHCR on main
```

The AWS adapters live next to the local implementations they replace: `DynamoDbIdempotencyStore` in
`idempotency/`, `SnsEventPublisher` in `outbox/`, `KmsDataKeyProvider` in `crypto/`; the SDK clients
are created in `config/AwsConfig`.

## Status

| Area | Status |
|---|---|
| Wallets, transfers, balance, statements; double-entry ledger; optimistic locking + escalation; indexes | Implemented and tested |
| Idempotency keys (JPA store), UPI/card/wallet payments (Strategy/Factory), card vault encryption | Implemented and tested |
| Redis token-bucket rate limiter, transactional outbox + relay, read-replica routing, metrics | Implemented and tested |
| Refunds with human approval (segregation of duties), audit log | Implemented and tested |
| Payments-ops agent: MCP server (tools + prompt) | Implemented and tested end to end with the MCP Java SDK client |
| Docker image, Docker Compose stack, GitHub Actions CI/CD (image published to GHCR) | Implemented; the image is built by CI |
| DynamoDB idempotency store, SNS event publisher, KMS data-key provider (AWS SDK for Java v2) | Implemented and tested (mocked SDK clients + real SDK calls to a local HTTP stub); **not deployed**, never run against AWS |
| Lambda receipts and alerts consumer ([`alert-lambda/`](alert-lambda/README.md)) | Implemented and tested; **not deployed**; receipts and alerts are logged, not yet sent by SES / SMS |
| AWS deployment: VPC, API Gateway, ALB, EC2 Auto Scaling, RDS Multi-AZ + replica, ElastiCache, DynamoDB tables, SNS/SQS, IAM, CloudWatch alarms | Designed, not deployed |
| Real UPI PSP / card acquirer (incl. refunds back to the network), payment reconciliation job, settlement-account sharding | Future work |

## Troubleshooting

On some Windows setups Redis/Netty or `java.net.http` fail with *"Unable to establish loopback
connection"*: the JDK cannot create its Unix-domain socket in `%TEMP%`. Add
`-Djdk.net.unixdomain.tmpdir=<a short writable folder>` (the Maven build already does this for tests).
