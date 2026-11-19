package com.ashadkhan.wallet.transfer;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Published (via the outbox) after a transfer commits. Consumers decide on alerts, e.g. a
 * low-balance alert from fromBalanceAfter, or a large-transfer alert from amount.
 */
public record TransferCompletedEvent(long transferId,
                                     long fromWalletId,
                                     long fromCustomerId,
                                     BigDecimal fromBalanceAfter,
                                     long toWalletId,
                                     long toCustomerId,
                                     BigDecimal amount,
                                     String currency,
                                     Instant occurredAt) {

    public static final String TYPE = "TRANSFER_COMPLETED";
}
