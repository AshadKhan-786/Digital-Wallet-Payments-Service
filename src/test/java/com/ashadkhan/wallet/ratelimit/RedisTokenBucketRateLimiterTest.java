package com.ashadkhan.wallet.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.ServerSocket;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

import com.ashadkhan.wallet.support.MutableClock;
import com.github.fppt.jedismock.RedisServer;
import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Runs the real token_bucket.lua through Spring Data Redis and Lettuce against jedis-mock, an
 * in-process Redis server written in Java (with Lua support), so no Docker or Redis install is needed.
 */
class RedisTokenBucketRateLimiterTest {

    private static RedisServer server;
    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redis;

    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-19T10:00:00Z"));
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @BeforeAll
    static void startRedis() throws IOException {
        server = RedisServer.newRedisServer().start();
        connectionFactory = connect(server.getBindPort());
        redis = new StringRedisTemplate(connectionFactory);
    }

    @AfterAll
    static void stopRedis() throws IOException {
        connectionFactory.destroy();
        server.stop();
    }

    @Test
    void allowsABurstUpToCapacityThenRejects() {
        RateLimiter limiter = limiter(redis, 3, 1.0);

        assertThat(limiter.tryAcquire("user:1")).isEqualTo(new RateLimitDecision(true, 2, 0));
        assertThat(limiter.tryAcquire("user:1")).isEqualTo(new RateLimitDecision(true, 1, 0));
        assertThat(limiter.tryAcquire("user:1")).isEqualTo(new RateLimitDecision(true, 0, 0));
        assertThat(limiter.tryAcquire("user:1")).isEqualTo(new RateLimitDecision(false, 0, 1000));
    }

    @Test
    void refillsAtTheConfiguredRate() {
        RateLimiter limiter = limiter(redis, 2, 4.0); // one token every 250 ms
        limiter.tryAcquire("user:2");
        limiter.tryAcquire("user:2");

        RateLimitDecision empty = limiter.tryAcquire("user:2");
        assertThat(empty.allowed()).isFalse();
        assertThat(empty.retryAfterMillis()).isEqualTo(250);

        clock.advance(Duration.ofMillis(250));
        assertThat(limiter.tryAcquire("user:2").allowed()).isTrue();
        clock.advance(Duration.ofMillis(100));
        RateLimitDecision partial = limiter.tryAcquire("user:2");
        assertThat(partial.allowed()).isFalse();
        assertThat(partial.retryAfterMillis()).isBetween(149L, 151L);
    }

    @Test
    void bucketsArePerKeyAndExpireWhenIdle() {
        RateLimiter limiter = limiter(redis, 3, 1.0);
        limiter.tryAcquire("user:3");
        limiter.tryAcquire("user:3");
        limiter.tryAcquire("user:3");

        assertThat(limiter.tryAcquire("user:4").allowed()).isTrue();
        Long ttl = redis.getExpire("rate_limit:user:3", TimeUnit.MILLISECONDS);
        assertThat(ttl).isBetween(1L, 3000L); // full again after capacity / rate = 3 s, then deleted
    }

    @Test
    void failsOpenWhenRedisIsUnreachable() throws IOException {
        LettuceConnectionFactory unreachable = connect(freePort());
        try {
            RateLimiter limiter = limiter(new StringRedisTemplate(unreachable), 3, 1.0);

            assertThat(limiter.tryAcquire("user:5")).isEqualTo(new RateLimitDecision(true, -1, 0));
            assertThat(meters.get("wallet.ratelimit.fail_open").counter().count()).isEqualTo(1);
        } finally {
            unreachable.destroy();
        }
    }

    private RateLimiter limiter(StringRedisTemplate template, int capacity, double refillPerSecond) {
        return new RedisTokenBucketRateLimiter(template, capacity, refillPerSecond, clock, meters);
    }

    private static LettuceConnectionFactory connect(int port) {
        LettuceClientConfiguration client = LettuceClientConfiguration.builder()
                .commandTimeout(Duration.ofSeconds(2))
                .clientOptions(ClientOptions.builder()
                        .socketOptions(SocketOptions.builder().connectTimeout(Duration.ofMillis(500)).build())
                        .build())
                .build();
        LettuceConnectionFactory factory = new LettuceConnectionFactory(
                new RedisStandaloneConfiguration("localhost", port), client);
        factory.afterPropertiesSet();
        factory.start();
        return factory;
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
