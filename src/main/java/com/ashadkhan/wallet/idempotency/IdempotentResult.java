package com.ashadkhan.wallet.idempotency;

/** @param replayed true when {@code body} is the stored response of an earlier request with the same key */
public record IdempotentResult<T>(T body, boolean replayed) {
}
