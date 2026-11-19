package com.ashadkhan.wallet.idempotency;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param store which {@link IdempotencyStore} to use ("jpa"; a DynamoDB adapter is planned)
 * @param lease how long an in-flight request owns its key before a retry may take it over
 * @param ttl   how long a completed response is kept for replay
 */
@ConfigurationProperties(prefix = "wallet.idempotency")
public record IdempotencyProperties(@DefaultValue("jpa") String store,
                                    @DefaultValue("30s") Duration lease,
                                    @DefaultValue("24h") Duration ttl) {
}
