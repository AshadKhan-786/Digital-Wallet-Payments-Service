package com.ashadkhan.wallet.ratelimit;

/**
 * Token-bucket rate limiter. Each caller has a bucket of {@code capacity} tokens that refills at
 * {@code refillPerSecond}; every request takes one token, and a request that finds the bucket empty
 * is rejected. So a caller may burst up to capacity, then sustain the refill rate.
 */
public interface RateLimiter {

    RateLimitDecision tryAcquire(String key);
}
