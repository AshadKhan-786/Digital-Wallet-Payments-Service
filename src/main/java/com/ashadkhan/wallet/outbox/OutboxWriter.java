package com.ashadkhan.wallet.outbox;

import java.time.Clock;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class OutboxWriter {

    private final OutboxEventRepository repository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public OutboxWriter(OutboxEventRepository repository, ObjectMapper objectMapper, Clock clock) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /**
     * Records an event in the caller's transaction (MANDATORY): it commits if and only if the
     * business change commits. Publishing directly to a broker here could announce a change that
     * then rolls back, or lose the event if the broker call fails after the commit.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void append(String aggregateType, Object aggregateId, String eventType, Object payload) {
        repository.save(OutboxEvent.pending(aggregateType, String.valueOf(aggregateId), eventType, toJson(payload),
                clock.instant()));
    }

    private String toJson(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize event " + payload.getClass().getSimpleName(), e);
        }
    }
}
