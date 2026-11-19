package com.ashadkhan.wallet.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param enabled         turn the limiter off entirely
 * @param store           "redis" (shared by all instances) or "memory" (one instance; tests and local runs)
 * @param capacity        bucket size: the largest burst a caller may send
 * @param refillPerSecond sustained requests per second per caller
 */
@ConfigurationProperties(prefix = "wallet.rate-limit")
public record RateLimitProperties(@DefaultValue("true") boolean enabled,
                                  @DefaultValue("redis") String store,
                                  @DefaultValue("20") int capacity,
                                  @DefaultValue("10") double refillPerSecond) {
}
