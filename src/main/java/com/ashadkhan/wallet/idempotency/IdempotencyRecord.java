package com.ashadkhan.wallet.idempotency;

import java.time.Instant;

/**
 * State of one Idempotency-Key.
 *
 * @param key          scope + client key, e.g. {@code transfer:42:9f1c...}
 * @param requestHash  SHA-256 of the first request's body; a retry must send the same body
 * @param responseBody JSON response to replay once COMPLETED
 * @param lockedUntil  lease: while IN_PROGRESS, the owner has until this instant to finish before
 *                     another request may take the key over (the owner may have crashed)
 * @param expiresAt    after this the record may be deleted (DynamoDB TTL / scheduled purge)
 */
public record IdempotencyRecord(String key,
                                String requestHash,
                                IdempotencyStatus status,
                                String responseBody,
                                Instant lockedUntil,
                                Instant expiresAt) {

    public static IdempotencyRecord inProgress(String key, String requestHash, Instant lockedUntil, Instant expiresAt) {
        return new IdempotencyRecord(key, requestHash, IdempotencyStatus.IN_PROGRESS, null, lockedUntil, expiresAt);
    }

    public boolean isCompleted() {
        return status == IdempotencyStatus.COMPLETED;
    }
}
