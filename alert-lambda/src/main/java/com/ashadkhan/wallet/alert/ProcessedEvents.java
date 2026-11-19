package com.ashadkhan.wallet.alert;

/**
 * The ids of events already handled. The outbox relay, SNS and SQS all deliver at least once, so
 * one event can arrive several times; its id is what tells a redelivery from a new event.
 */
interface ProcessedEvents {

    boolean contains(String eventId);

    void add(String eventId);
}
