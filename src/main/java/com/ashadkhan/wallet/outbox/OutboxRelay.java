package com.ashadkhan.wallet.outbox;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moves committed events from the outbox table to the broker. This is the asynchronous,
 * eventually consistent half of the system: the ledger is already correct before this runs.
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final Duration MAX_BACKOFF = Duration.ofMinutes(5);

    private final OutboxEventRepository repository;
    private final EventPublisher publisher;
    private final OutboxProperties properties;
    private final Clock clock;
    private final Counter published;
    private final Counter failedAttempts;

    public OutboxRelay(OutboxEventRepository repository, EventPublisher publisher, OutboxProperties properties,
                       Clock clock, MeterRegistry meterRegistry) {
        this.repository = repository;
        this.publisher = publisher;
        this.properties = properties;
        this.clock = clock;
        this.published = Counter.builder("wallet.outbox.published").register(meterRegistry);
        this.failedAttempts = Counter.builder("wallet.outbox.publish_failures").register(meterRegistry);
        // Backlog of unpublished events: the metric a CloudWatch alarm watches.
        Gauge.builder("wallet.outbox.pending", repository, r -> r.countByStatus(OutboxStatus.PENDING))
                .register(meterRegistry);
    }

    /** Publishes one batch of due events. @return how many were published */
    @Transactional
    public int publishDueEvents() {
        Instant now = clock.instant();
        List<OutboxEvent> batch = repository.findDue(OutboxStatus.PENDING, now, Limit.of(properties.batchSize()));
        int count = 0;
        for (OutboxEvent event : batch) {
            try {
                publisher.publish(event);
                event.markPublished(now);
                count++;
            } catch (RuntimeException e) {
                event.markAttemptFailed(e.toString(), now.plus(backoff(event.getAttempts() + 1)), properties.maxAttempts());
                failedAttempts.increment();
                log.warn("Publishing outbox event {} failed (attempt {}): {}", event.getId(), event.getAttempts(), e.toString());
            }
        }
        published.increment(count);
        return count;
    }

    /** 2, 4, 8, ... seconds, capped at 5 minutes. */
    static Duration backoff(int attempt) {
        Duration delay = Duration.ofSeconds(1L << Math.min(attempt, 20));
        return delay.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : delay;
    }
}
