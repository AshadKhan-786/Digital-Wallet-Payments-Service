package com.ashadkhan.wallet.ratelimit;

import java.time.Clock;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@ConditionalOnProperty(name = "wallet.rate-limit.enabled", havingValue = "true", matchIfMissing = true)
public class RateLimitConfig {

    @Bean
    @ConditionalOnProperty(name = "wallet.rate-limit.store", havingValue = "redis", matchIfMissing = true)
    public RateLimiter redisRateLimiter(StringRedisTemplate redis, RateLimitProperties properties, Clock clock,
                                        MeterRegistry meterRegistry) {
        return new RedisTokenBucketRateLimiter(redis, properties.capacity(), properties.refillPerSecond(), clock,
                meterRegistry);
    }

    @Bean
    @ConditionalOnProperty(name = "wallet.rate-limit.store", havingValue = "memory")
    public RateLimiter inMemoryRateLimiter(RateLimitProperties properties, Clock clock) {
        return new InMemoryTokenBucketRateLimiter(properties.capacity(), properties.refillPerSecond(), clock);
    }

    @Bean
    public WebMvcConfigurer rateLimitWebConfigurer(RateLimiter rateLimiter, RateLimitProperties properties,
                                                   MeterRegistry meterRegistry) {
        Counter rejected = Counter.builder("wallet.ratelimit.rejected")
                .description("Requests rejected with 429").register(meterRegistry);
        RateLimitInterceptor interceptor = new RateLimitInterceptor(rateLimiter, properties.capacity(), rejected);
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(interceptor)
                        .addPathPatterns("/api/**")
                        .excludePathPatterns("/api/v1/admin/**");
            }
        };
    }
}
