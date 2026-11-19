package com.ashadkhan.wallet.idempotency;

import java.time.Instant;
import java.util.Optional;

/**
 * Storage for Idempotency-Key records, kept separate from the ledger's database transaction so it
 * can live in another system. Every method is a single atomic operation:
 *
 * <pre>
 * method        JPA store (this repo)                      DynamoDB adapter (planned)
 * tryCreate     INSERT; duplicate primary key -> false      PutItem, ConditionExpression attribute_not_exists(pk)
 * find          SELECT by primary key                       GetItem, ConsistentRead = true
 * tryTakeOver   UPDATE ... WHERE locked_until = :expected   UpdateItem, ConditionExpression lockedUntil = :expected
 * complete      UPDATE status, response_body                UpdateItem
 * delete        DELETE by primary key                       DeleteItem
 * (expiry)      scheduled purge on expires_at              native TTL attribute
 * </pre>
 */
public interface IdempotencyStore {

    /** Inserts the record only if the key is new. @return true if this caller now owns the key. */
    boolean tryCreate(IdempotencyRecord record);

    Optional<IdempotencyRecord> find(String key);

    /**
     * Compare-and-set on the lease of an IN_PROGRESS record whose owner timed out: succeeds only if
     * the lease is still {@code expectedLockedUntil}, so exactly one of several retries wins.
     */
    boolean tryTakeOver(String key, Instant expectedLockedUntil, Instant newLockedUntil);

    /** Marks the key COMPLETED and stores the response to replay. */
    void complete(String key, String responseBody);

    /** Frees the key, e.g. after a failed request that changed nothing. */
    void delete(String key);
}
