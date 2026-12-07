# Wallet alert Lambda

An SQS-triggered AWS Lambda function that turns the wallet service's events into receipts and alerts. It is a
separate Maven project with no Spring (a small jar starts fast) and it shares no classes with the
service: it reads the event JSON fields it needs, so the service can add fields without breaking it.

**Status: implemented and unit-tested; not deployed.** Receipts and alerts are written to CloudWatch Logs as JSON
lines (`LoggingAlertSender`); sending them by SES email or SNS SMS is one more `AlertSender`.

```mermaid
flowchart LR
    relay["wallet-service<br/>outbox relay"] -->|"SNS Publish<br/>attributes: eventType, aggregateType, eventId"| topic["SNS topic<br/>wallet-events"]
    topic -->|"filter: eventType<br/>raw message delivery"| queue["SQS alerts queue"]
    queue -->|"batches of up to 10"| fn["AlertHandler"]
    fn <-->|"seen this eventId?"| ddb[("DynamoDB<br/>processed event ids, TTL 14 days")]
    fn --> logs["Receipts and alerts as JSON lines<br/>(CloudWatch Logs)"]
    queue -.->|"after 5 failed receives"| dlq["Dead-letter queue"]
```

## Receipts (`ReceiptRules`)

| Event | Receipt |
|---|---|
| `TRANSFER_COMPLETED` | `TRANSFER_RECEIPT` to the sender (amount, both wallets, balance after); `MONEY_RECEIVED` to the recipient |
| `PAYMENT_SUCCEEDED` | `PAYMENT_RECEIPT` to the payer, with the masked instrument |
| `REFUND_COMPLETED` | `REFUND_RECEIPT` to the customer whose payment was refunded |

A failed payment gets no receipt. The events come from the service's transactional outbox, so a
receipt is only ever sent for money that actually moved.

## Alerts (`AlertRules`)

| Event | Condition | Alert |
|---|---|---|
| `TRANSFER_COMPLETED` | `amount` at or above the large-transfer threshold for its currency | `LARGE_TRANSFER`, to the sender |
| `TRANSFER_COMPLETED` | `fromBalanceAfter` below the low-balance threshold, and the balance before (`fromBalanceAfter + amount`) was not | `LOW_BALANCE`, to the sender: once, not on every transfer while the balance stays low |
| `PAYMENT_FAILED` | has a `gatewayReference`: the network took the money but the ledger refused it | `REVERSAL_NEEDED`, to operations |
| anything else | | none (a declined payment has no gateway reference: no money moved) |

Thresholds are per currency, and amounts are read as `BigDecimal`, never `double`.

## Delivery guarantees (`AlertHandler`)

- **Duplicates are dropped by event id.** The outbox relay, SNS and SQS all deliver at least once. The
  handler skips an event whose id is in the DynamoDB table, and records the id only *after* the
  alerts were sent. A crash between the two repeats an alert but never loses one: a second "reverse
  this payment" is harmless, a missing one is not.
- **One bad message does not fail the batch.** Failed messages are returned in `batchItemFailures`,
  so SQS redelivers only those; after `maxReceiveCount` receives they move to the dead-letter queue.

## Configuration (environment variables)

| Variable | Default | Meaning |
|---|---|---|
| `PROCESSED_EVENTS_TABLE` | required | DynamoDB table: partition key `eventId` (String), TTL attribute `expiresAt` |
| `LARGE_TRANSFER_THRESHOLDS` | `INR=50000,USD=1000` | Per currency |
| `LOW_BALANCE_THRESHOLDS` | `INR=500,USD=10` | Per currency |
| `AWS_REGION` and credentials | set by Lambda | Read directly from the environment, skipping the SDK's discovery chains (faster cold start) |

## Deployment settings (designed, not deployed)

- Runtime `java17` (or `java21`); handler `com.ashadkhan.wallet.alert.AlertHandler::handleRequest`;
  artifact `target/wallet-alert-lambda.jar` (all dependencies shaded in).
- SNS subscription of the alerts queue: `RawMessageDelivery = true` (the handler reads the event id and
  type from SQS message attributes) and filter policy `{"eventType": ["TRANSFER_COMPLETED", "PAYMENT_SUCCEEDED", "PAYMENT_FAILED", "REFUND_COMPLETED"]}`.
- Event source mapping: batch size 10, `FunctionResponseTypes = ["ReportBatchItemFailures"]`.
- Queue: visibility timeout at least 6 × the function timeout (AWS guidance); redrive policy
  `maxReceiveCount = 5` to a dead-letter queue, with a CloudWatch alarm on its depth.
- IAM role: `dynamodb:GetItem` and `dynamodb:PutItem` on the processed-events table, plus the managed
  policy `AWSLambdaSQSQueueExecutionRole` (receive and delete messages, write logs).

## Build and test

From the repository root (the service's Maven wrapper works for this project too):

```bash
./mvnw -f alert-lambda/pom.xml test       # 24 tests, no AWS account needed
./mvnw -f alert-lambda/pom.xml package    # target/wallet-alert-lambda.jar
```
