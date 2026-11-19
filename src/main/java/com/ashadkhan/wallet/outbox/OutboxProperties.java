package com.ashadkhan.wallet.outbox;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param batchSize   events locked and published per relay round
 * @param maxAttempts publish attempts before an event is parked as FAILED
 */
@ConfigurationProperties(prefix = "wallet.outbox")
public record OutboxProperties(@DefaultValue("100") int batchSize,
                               @DefaultValue("10") int maxAttempts) {
}
