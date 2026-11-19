package com.ashadkhan.wallet.idempotency;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Test double with the same atomic semantics as the JPA and DynamoDB stores. */
class InMemoryIdempotencyStore implements IdempotencyStore {

    private final ConcurrentMap<String, IdempotencyRecord> records = new ConcurrentHashMap<>();

    @Override
    public boolean tryCreate(IdempotencyRecord record) {
        return records.putIfAbsent(record.key(), record) == null;
    }

    @Override
    public Optional<IdempotencyRecord> find(String key) {
        return Optional.ofNullable(records.get(key));
    }

    @Override
    public boolean tryTakeOver(String key, Instant expectedLockedUntil, Instant newLockedUntil) {
        IdempotencyRecord current = records.get(key);
        if (current == null || current.isCompleted() || !current.lockedUntil().equals(expectedLockedUntil)) {
            return false;
        }
        IdempotencyRecord renewed = new IdempotencyRecord(key, current.requestHash(), current.status(),
                current.responseBody(), newLockedUntil, current.expiresAt());
        return records.replace(key, current, renewed);
    }

    @Override
    public void complete(String key, String responseBody) {
        records.computeIfPresent(key, (k, r) -> new IdempotencyRecord(k, r.requestHash(),
                IdempotencyStatus.COMPLETED, responseBody, r.lockedUntil(), r.expiresAt()));
    }

    @Override
    public void delete(String key) {
        records.remove(key);
    }
}
