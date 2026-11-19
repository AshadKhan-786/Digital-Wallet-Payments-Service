package com.ashadkhan.wallet.payment;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentResponse(long paymentId,
                              PaymentMethod method,
                              PaymentStatus status,
                              BigDecimal amount,
                              String currency,
                              long destinationWalletId,
                              String instrument,
                              String gatewayReference,
                              String failureReason,
                              Long ledgerTransactionId,
                              Instant createdAt) {

    static PaymentResponse from(Payment payment) {
        return new PaymentResponse(payment.getId(), payment.getMethod(), payment.getStatus(), payment.getAmount(),
                payment.getCurrency(), payment.getDestinationWalletId(), payment.getInstrument(),
                payment.getGatewayReference(), payment.getFailureReason(), payment.getLedgerTransactionId(),
                payment.getCreatedAt());
    }
}
