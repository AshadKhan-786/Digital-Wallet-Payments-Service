package com.ashadkhan.wallet.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Local stand-in for the SNS publisher (wallet.events.publisher=log, the default). */
@Component
@ConditionalOnProperty(name = "wallet.events.publisher", havingValue = "log", matchIfMissing = true)
public class LoggingEventPublisher implements EventPublisher {

    private static final Logger log = LoggerFactory.getLogger(LoggingEventPublisher.class);

    @Override
    public void publish(OutboxEvent event) {
        log.info("event id={} type={} {}={} payload={}", event.getId(), event.getEventType(),
                event.getAggregateType(), event.getAggregateId(), event.getPayload());
    }
}
