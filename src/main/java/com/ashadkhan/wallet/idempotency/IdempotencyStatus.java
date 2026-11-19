package com.ashadkhan.wallet.idempotency;

public enum IdempotencyStatus {
    /** A request with this key is executing (or its owner crashed; see the lease in IdempotencyRecord). */
    IN_PROGRESS,
    /** Finished; the stored response is replayed to retries. */
    COMPLETED
}
