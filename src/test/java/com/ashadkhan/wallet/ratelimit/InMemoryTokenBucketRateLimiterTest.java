package com.ashadkhan.wallet.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.ashadkhan.wallet.support.MutableClock;
import org.junit.jupiter.api.Test;

class InMemoryTokenBucketRateLimiterTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-19T10:00:00Z"));
    private final RateLimiter limiter = new InMemoryTokenBucketRateLimiter(3, 1.0, clock);

    @Test
    void allowsABurstUpToCapacityThenRejects() {
        assertThat(limiter.tryAcquire("user:1")).isEqualTo(new RateLimitDecision(true, 2, 0));
        assertThat(limiter.tryAcquire("user:1")).isEqualTo(new RateLimitDecision(true, 1, 0));
        assertThat(limiter.tryAcquire("user:1")).isEqualTo(new RateLimitDecision(true, 0, 0));
        assertThat(limiter.tryAcquire("user:1")).isEqualTo(new RateLimitDecision(false, 0, 1000));
    }

    @Test
    void refillsAtTheConfiguredRate() {
        drain("user:2");

        clock.advance(Duration.ofMillis(999));
        assertThat(limiter.tryAcquire("user:2").allowed()).isFalse();
        clock.advance(Duration.ofMillis(1));
        assertThat(limiter.tryAcquire("user:2").allowed()).isTrue();
    }

    @Test
    void idleBucketNeverHoldsMoreThanCapacity() {
        drain("user:3");
        clock.advance(Duration.ofHours(1));

        assertThat(drain("user:3")).isEqualTo(3);
    }

    @Test
    void eachKeyHasItsOwnBucket() {
        drain("user:4");

        assertThat(limiter.tryAcquire("user:5").allowed()).isTrue();
    }

    @Test
    void concurrentCallersCannotSpendMoreThanTheBucketHolds() throws Exception {
        RateLimiter tight = new InMemoryTokenBucketRateLimiter(50, 0.001, clock);
        ExecutorService pool = Executors.newFixedThreadPool(16);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return tight.tryAcquire("user:hot").allowed();
            }));
        }
        start.countDown();
        int allowed = 0;
        for (Future<Boolean> result : results) {
            allowed += result.get() ? 1 : 0;
        }
        pool.shutdown();

        assertThat(allowed).isEqualTo(50);
    }

    /** Takes tokens until rejected; returns how many were allowed. */
    private int drain(String key) {
        int allowed = 0;
        while (limiter.tryAcquire(key).allowed()) {
            allowed++;
        }
        return allowed;
    }
}
