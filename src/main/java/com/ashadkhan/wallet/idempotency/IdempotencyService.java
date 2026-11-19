package com.ashadkhan.wallet.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.function.Supplier;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Makes a POST safe to retry. The first request with a key runs; any retry with the same key and
 * body gets the first response back without running again.
 *
 * <pre>
 * tryCreate(key)  -- won --> run action --> complete(key, response) --> 201
 *       |                        \-- action threw --> delete(key), rethrow (nothing was posted)
 *       \-- lost --> find(key)
 *                     |- different body      --> 422 IDEMPOTENCY_KEY_REUSED
 *                     |- COMPLETED           --> replay stored response
 *                     |- IN_PROGRESS, lease  --> 409 REQUEST_IN_PROGRESS (client retries later)
 *                     \- IN_PROGRESS, lease expired (owner crashed) --> take over, run action
 * </pre>
 *
 * A run after a take-over cannot double-charge either: the ledger's unique reference makes the
 * action return the already-posted result (see TransferService).
 */
@Service
public class IdempotencyService {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyService.class);

    private final IdempotencyStore store;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final IdempotencyProperties properties;
    private final Counter replays;

    public IdempotencyService(IdempotencyStore store, ObjectMapper objectMapper, Clock clock,
                              IdempotencyProperties properties, MeterRegistry meterRegistry) {
        this.store = store;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.properties = properties;
        this.replays = Counter.builder("wallet.idempotency.replays")
                .description("Requests answered with a stored response")
                .register(meterRegistry);
    }

    /**
     * @param scope   namespace for the key, e.g. "transfer:42", so one client's keys never clash with another's
     * @param request the request body; its hash detects a key reused for a different request
     */
    public <T> IdempotentResult<T> execute(String scope, String clientKey, Object request,
                                           Class<T> responseType, Supplier<T> action) {
        IdempotencyKeys.requireValid(clientKey);
        String key = scope + ":" + clientKey;
        String requestHash = sha256(toJson(request));
        Instant now = clock.instant();

        boolean owner = store.tryCreate(IdempotencyRecord.inProgress(
                key, requestHash, now.plus(properties.lease()), now.plus(properties.ttl())));
        if (!owner) {
            Optional<T> stored = resolveExisting(key, requestHash, responseType, now);
            if (stored.isPresent()) {
                replays.increment();
                return new IdempotentResult<>(stored.get(), true);
            }
            // We took over an abandoned key and now own it.
        }

        T response;
        try {
            response = action.get();
        } catch (RuntimeException e) {
            release(key, e);
            throw e;
        }
        store.complete(key, toJson(response));
        return new IdempotentResult<>(response, false);
    }

    private <T> Optional<T> resolveExisting(String key, String requestHash, Class<T> responseType, Instant now) {
        IdempotencyRecord existing = store.find(key).orElseThrow(IdempotencyService::inProgress);
        if (!existing.requestHash().equals(requestHash)) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
                    "This Idempotency-Key was already used with a different request");
        }
        if (existing.isCompleted()) {
            return Optional.of(fromJson(existing.responseBody(), responseType));
        }
        if (existing.lockedUntil().isAfter(now)) {
            throw inProgress();
        }
        if (!store.tryTakeOver(key, existing.lockedUntil(), now.plus(properties.lease()))) {
            throw inProgress(); // another retry took it over first
        }
        log.warn("Took over abandoned idempotency key {}", key);
        return Optional.empty();
    }

    /** The action failed and rolled back, so nothing happened: free the key so a retry can run. */
    private void release(String key, RuntimeException cause) {
        try {
            store.delete(key);
        } catch (RuntimeException e) {
            cause.addSuppressed(e); // the lease will expire and a retry can take the key over
        }
    }

    private static ApiException inProgress() {
        return new ApiException(ErrorCode.REQUEST_IN_PROGRESS,
                "A request with this Idempotency-Key is still being processed; retry shortly");
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize " + value.getClass().getSimpleName(), e);
        }
    }

    private <T> T fromJson(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot read stored " + type.getSimpleName(), e);
        }
    }

    static String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
