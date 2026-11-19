package com.ashadkhan.wallet.ratelimit;

import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * The same algorithm as token_bucket.lua, in process memory. Only correct for a single instance
 * (each instance would have its own buckets), so it backs tests and the 'local' profile.
 */
public class InMemoryTokenBucketRateLimiter implements RateLimiter {

    private final int capacity;
    private final double tokensPerMilli;
    private final Clock clock;
    private final ConcurrentMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    public InMemoryTokenBucketRateLimiter(int capacity, double refillPerSecond, Clock clock) {
        this.capacity = capacity;
        this.tokensPerMilli = refillPerSecond / 1000.0;
        this.clock = clock;
    }

    @Override
    public RateLimitDecision tryAcquire(String key) {
        long now = clock.millis();
        return buckets.computeIfAbsent(key, k -> new Bucket(capacity, now)).take(now);
    }

    private final class Bucket {
        private double tokens;
        private long lastRefill;

        Bucket(double tokens, long now) {
            this.tokens = tokens;
            this.lastRefill = now;
        }

        synchronized RateLimitDecision take(long now) {
            tokens = Math.min(capacity, tokens + Math.max(0, now - lastRefill) * tokensPerMilli);
            lastRefill = Math.max(lastRefill, now);
            if (tokens >= 1) {
                tokens -= 1;
                return new RateLimitDecision(true, (long) tokens, 0);
            }
            return new RateLimitDecision(false, 0, (long) Math.ceil((1 - tokens) / tokensPerMilli));
        }
    }
}
