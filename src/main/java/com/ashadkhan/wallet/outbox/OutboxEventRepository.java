package com.ashadkhan.wallet.outbox;

import java.time.Instant;
import java.util.List;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    /**
     * The next due events, oldest first, locked with {@code FOR UPDATE SKIP LOCKED} (lock timeout -2):
     * when several service instances run the relay at once, each one takes different rows instead
     * of waiting for, or double-publishing, another instance's batch. The ORDER BY matches the index
     * (status, next_attempt_at, id), so a batch never has to sort the whole backlog.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            select e from OutboxEvent e where e.status = :status and e.nextAttemptAt <= :now
            order by e.nextAttemptAt, e.id
            """)
    List<OutboxEvent> findDue(@Param("status") OutboxStatus status, @Param("now") Instant now, Limit limit);

    long countByStatus(OutboxStatus status);

    List<OutboxEvent> findByAggregateTypeAndAggregateIdOrderByIdAsc(String aggregateType, String aggregateId);
}
