package com.ashadkhan.wallet.outbox;

public enum OutboxStatus {
    /** Waiting to be published (or to be retried after a failed attempt). */
    PENDING,
    PUBLISHED,
    /** Gave up after max attempts: a dead letter for an operator (alarmed on in CloudWatch). */
    FAILED
}
