package com.ashadkhan.wallet.ratelimit;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

/**
 * Token bucket shared by every instance of the service: the bucket lives in Redis (ElastiCache in
 * AWS) and is updated by one Lua script, so the read-refill-take-write sequence is atomic.
 * One round trip per request; idle buckets expire on their own.
 */
public class RedisTokenBucketRateLimiter implements RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RedisTokenBucketRateLimiter.class);
    private static final long LOG_EVERY_MS = 10_000;

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> TOKEN_BUCKET =
            RedisScript.of(new ClassPathResource("ratelimit/token_bucket.lua"), List.class);

    private final StringRedisTemplate redis;
    private final int capacity;
    private final double refillPerSecond;
    private final Clock clock;
    private final Counter failOpen;
    private final AtomicLong lastWarning = new AtomicLong();

    public RedisTokenBucketRateLimiter(StringRedisTemplate redis, int capacity, double refillPerSecond, Clock clock,
                                       MeterRegistry meterRegistry) {
        this.redis = redis;
        this.capacity = capacity;
        this.refillPerSecond = refillPerSecond;
        this.clock = clock;
        this.failOpen = Counter.builder("wallet.ratelimit.fail_open")
                .description("Requests let through because Redis was unavailable")
                .register(meterRegistry);
    }

    @Override
    public RateLimitDecision tryAcquire(String key) {
        try {
            List<?> result = redis.execute(TOKEN_BUCKET, List.of("rate_limit:" + key),
                    String.valueOf(capacity), String.valueOf(refillPerSecond), String.valueOf(clock.millis()));
            return new RateLimitDecision(toLong(result.get(0)) == 1, toLong(result.get(1)), toLong(result.get(2)));
        } catch (DataAccessException e) {
            // Fail open: the limiter protects capacity, it must not take payments down with it.
            failOpen.increment();
            warnAtMostEvery10Seconds(e);
            return RateLimitDecision.unmetered();
        }
    }

    private static long toLong(Object value) {
        return value instanceof Number number ? number.longValue() : Long.parseLong(value.toString());
    }

    private void warnAtMostEvery10Seconds(DataAccessException e) {
        long now = clock.millis();
        long last = lastWarning.get();
        if (now - last >= LOG_EVERY_MS && lastWarning.compareAndSet(last, now)) {
            log.warn("Rate limiter unavailable, letting requests through: {}", e.getMessage());
        }
    }
}
