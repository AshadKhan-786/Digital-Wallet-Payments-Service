package com.ashadkhan.wallet.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import com.ashadkhan.wallet.support.MutableClock;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

/** The decision logic of IdempotencyService, with an in-memory store and a controllable clock. */
class IdempotencyServiceTest {

    private static final Duration LEASE = Duration.ofSeconds(30);

    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-19T10:00:00Z"));
    private final InMemoryIdempotencyStore store = new InMemoryIdempotencyStore();
    private final IdempotencyService service = new IdempotencyService(store, new ObjectMapper(), clock,
            new IdempotencyProperties("memory", LEASE, Duration.ofHours(24)), new SimpleMeterRegistry());
    private final AtomicInteger executions = new AtomicInteger();

    record Request(String to, int amount) {
    }

    record Response(int id) {
    }

    @Test
    void firstRequestRunsAndRetriesReplayItsResponse() {
        IdempotentResult<Response> first = run("key-1", new Request("bob", 10));
        IdempotentResult<Response> retry = run("key-1", new Request("bob", 10));

        assertThat(first.replayed()).isFalse();
        assertThat(retry.replayed()).isTrue();
        assertThat(retry.body()).isEqualTo(first.body());
        assertThat(executions).hasValue(1);
    }

    @Test
    void keyReusedForADifferentRequestIsRejected() {
        run("key-2", new Request("bob", 10));

        assertThatThrownBy(() -> run("key-2", new Request("bob", 99)))
                .extracting(e -> ((ApiException) e).code())
                .isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
        assertThat(executions).hasValue(1);
    }

    @Test
    void sameKeyInDifferentScopesIsIndependent() {
        service.execute("transfer:1", "shared", new Request("x", 1), Response.class, this::action);
        IdempotentResult<Response> other =
                service.execute("transfer:2", "shared", new Request("x", 1), Response.class, this::action);

        assertThat(other.replayed()).isFalse();
        assertThat(executions).hasValue(2);
    }

    @Test
    void requestStillInFlightGetsConflict() throws Exception {
        String hash = hashOf(new Request("bob", 10));
        Instant now = clock.instant();
        store.tryCreate(IdempotencyRecord.inProgress("transfer:1:key-3", hash, now.plus(LEASE), now.plusSeconds(3600)));

        assertThatThrownBy(() -> run("key-3", new Request("bob", 10)))
                .extracting(e -> ((ApiException) e).code())
                .isEqualTo(ErrorCode.REQUEST_IN_PROGRESS);
        assertThat(executions).hasValue(0);
    }

    @Test
    void abandonedKeyIsTakenOverOnceItsLeaseExpires() throws Exception {
        String hash = hashOf(new Request("bob", 10));
        Instant now = clock.instant();
        store.tryCreate(IdempotencyRecord.inProgress("transfer:1:key-4", hash, now.plus(LEASE), now.plusSeconds(3600)));

        clock.advance(LEASE.plusSeconds(1)); // the owner crashed and never completed
        IdempotentResult<Response> result = run("key-4", new Request("bob", 10));

        assertThat(result.replayed()).isFalse();
        assertThat(executions).hasValue(1);
        assertThat(store.find("transfer:1:key-4")).get().extracting(IdempotencyRecord::status)
                .isEqualTo(IdempotencyStatus.COMPLETED);
    }

    @Test
    void failedRequestFreesTheKeySoARetryRuns() {
        assertThatThrownBy(() -> service.execute("transfer:1", "key-5", new Request("bob", 10), Response.class,
                () -> {
                    throw new ApiException(ErrorCode.INSUFFICIENT_FUNDS, "no money");
                }))
                .isInstanceOf(ApiException.class);
        assertThat(store.find("transfer:1:key-5")).isEmpty();

        IdempotentResult<Response> retry = run("key-5", new Request("bob", 10));
        assertThat(retry.replayed()).isFalse();
        assertThat(executions).hasValue(1);
    }

    @Test
    void malformedKeysAreRejected() {
        assertThatThrownBy(() -> run("has spaces", new Request("bob", 10)))
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.INVALID_IDEMPOTENCY_KEY);
        assertThatThrownBy(() -> run("x".repeat(65), new Request("bob", 10)))
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.INVALID_IDEMPOTENCY_KEY);
    }

    private static String hashOf(Request request) throws Exception {
        return IdempotencyService.sha256(new ObjectMapper().writeValueAsString(request));
    }

    private IdempotentResult<Response> run(String key, Request request) {
        return service.execute("transfer:1", key, request, Response.class, this::action);
    }

    private Response action() {
        return new Response(executions.incrementAndGet());
    }
}
