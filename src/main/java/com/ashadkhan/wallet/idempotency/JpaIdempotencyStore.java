package com.ashadkhan.wallet.idempotency;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Idempotency store on the service's own database. Each operation runs in its own short transaction
 * (REQUIRES_NEW): the store is deliberately independent of the business transaction, exactly as a
 * DynamoDB table would be, so swapping the implementation does not change the semantics.
 */
@Component
@ConditionalOnProperty(name = "wallet.idempotency.store", havingValue = "jpa", matchIfMissing = true)
public class JpaIdempotencyStore implements IdempotencyStore {

    private static final Logger log = LoggerFactory.getLogger(JpaIdempotencyStore.class);

    private final IdempotencyKeyRepository repository;
    private final TransactionTemplate tx;
    private final Clock clock;

    public JpaIdempotencyStore(IdempotencyKeyRepository repository, PlatformTransactionManager transactionManager,
                               Clock clock) {
        this.repository = repository;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    @Override
    public boolean tryCreate(IdempotencyRecord record) {
        try {
            tx.executeWithoutResult(status -> repository.saveAndFlush(IdempotencyKeyEntity.newRecord(record, clock.instant())));
            return true;
        } catch (DataIntegrityViolationException | ConcurrencyFailureException e) {
            return false; // the key exists, or another request is inserting it at this moment
        }
    }

    @Override
    public Optional<IdempotencyRecord> find(String key) {
        return tx.execute(status -> repository.findById(key).map(IdempotencyKeyEntity::toRecord));
    }

    @Override
    public boolean tryTakeOver(String key, Instant expectedLockedUntil, Instant newLockedUntil) {
        Integer updated = tx.execute(status ->
                repository.extendLease(key, IdempotencyStatus.IN_PROGRESS, expectedLockedUntil, newLockedUntil));
        return updated != null && updated == 1;
    }

    @Override
    public void complete(String key, String responseBody) {
        tx.executeWithoutResult(status -> repository.complete(key, IdempotencyStatus.COMPLETED, responseBody));
    }

    @Override
    public void delete(String key) {
        tx.executeWithoutResult(status -> repository.deleteById(key));
    }

    /** DynamoDB would expire keys with its TTL attribute; here a periodic sweep does it. */
    @Scheduled(fixedDelayString = "${wallet.idempotency.purge-interval-ms:3600000}",
               initialDelayString = "${wallet.idempotency.purge-interval-ms:3600000}")
    public void purgeExpired() {
        Integer purged = tx.execute(status -> repository.deleteExpired(clock.instant()));
        if (purged != null && purged > 0) {
            log.info("Purged {} expired idempotency keys", purged);
        }
    }
}
