package com.ashadkhan.wallet.outbox;

/**
 * Port to the message broker. The local implementation logs; the planned AWS adapter publishes to
 * an SNS topic that fans out to SQS queues consumed by Lambda functions (alerts, analytics).
 *
 * <p>Delivery is at-least-once: if the process dies after publishing but before marking the event
 * as published, it is published again. Consumers must drop duplicates by event id.
 */
public interface EventPublisher {

    /** @throws RuntimeException if the broker did not accept the event (the relay retries later) */
    void publish(OutboxEvent event);
}
