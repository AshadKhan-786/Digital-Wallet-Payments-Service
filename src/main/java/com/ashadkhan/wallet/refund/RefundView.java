package com.ashadkhan.wallet.refund;

import java.math.BigDecimal;
import java.time.Instant;

public record RefundView(long refundId,
                         long paymentId,
                         long customerId,
                         long walletId,
                         BigDecimal amount,
                         String currency,
                         RefundStatus status,
                         String reason,
                         String requestedBy,
                         String decidedBy,
                         String decisionNote,
                         Long ledgerTransactionId,
                         Instant createdAt,
                         Instant decidedAt) {

    static RefundView from(Refund refund) {
        return new RefundView(refund.getId(), refund.getPaymentId(), refund.getCustomerId(), refund.getWalletId(),
                refund.getAmount(), refund.getCurrency(), refund.getStatus(), refund.getReason(),
                refund.getRequestedBy(), refund.getDecidedBy(), refund.getDecisionNote(),
                refund.getLedgerTransactionId(), refund.getCreatedAt(), refund.getDecidedAt());
    }
}
