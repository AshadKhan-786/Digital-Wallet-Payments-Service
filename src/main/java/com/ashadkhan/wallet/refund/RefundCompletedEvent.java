package com.ashadkhan.wallet.refund;

import java.math.BigDecimal;
import java.time.Instant;

/** Published (via the outbox) when an approved refund has been posted; the alert Lambda sends the receipt. */
public record RefundCompletedEvent(long refundId,
                                   long paymentId,
                                   long customerId,
                                   long walletId,
                                   BigDecimal amount,
                                   String currency,
                                   String approvedBy,
                                   Instant occurredAt) {

    public static final String TYPE = "REFUND_COMPLETED";

    static RefundCompletedEvent from(Refund refund) {
        return new RefundCompletedEvent(refund.getId(), refund.getPaymentId(), refund.getCustomerId(),
                refund.getWalletId(), refund.getAmount(), refund.getCurrency(), refund.getDecidedBy(),
                refund.getDecidedAt());
    }
}
