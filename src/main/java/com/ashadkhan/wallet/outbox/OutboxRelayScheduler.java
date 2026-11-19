package com.ashadkhan.wallet.outbox;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the relay on every instance; SKIP LOCKED keeps the instances out of each other's way. */
@Component
@ConditionalOnProperty(name = "wallet.outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelayScheduler {

    private final OutboxRelay relay;
    private final OutboxProperties properties;

    public OutboxRelayScheduler(OutboxRelay relay, OutboxProperties properties) {
        this.relay = relay;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${wallet.outbox.relay.interval-ms:500}")
    public void relay() {
        // Keep going while batches come back full, so a backlog drains at publish speed, not one batch per tick.
        while (relay.publishDueEvents() == properties.batchSize()) {
            // next batch
        }
    }
}
