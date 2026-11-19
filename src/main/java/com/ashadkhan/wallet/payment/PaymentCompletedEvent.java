package com.ashadkhan.wallet.payment;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Published (via the outbox) when a payment reaches SUCCEEDED or FAILED. A FAILED payment with a
 * gatewayReference was authorised by the network but not posted: a consumer must reverse it.
 */
public record PaymentCompletedEvent(long paymentId,
                                    PaymentStatus status,
                                    PaymentMethod method,
                                    long payerCustomerId,
                                    long destinationWalletId,
                                    BigDecimal amount,
                                    String currency,
                                    String instrument,
                                    String gatewayReference,
                                    String failureReason,
                                    Instant occurredAt) {

    static PaymentCompletedEvent from(Payment payment) {
        return new PaymentCompletedEvent(payment.getId(), payment.getStatus(), payment.getMethod(),
                payment.getCustomerId(), payment.getDestinationWalletId(), payment.getAmount(), payment.getCurrency(),
                payment.getInstrument(), payment.getGatewayReference(), payment.getFailureReason(),
                payment.getUpdatedAt());
    }

    String type() {
        return "PAYMENT_" + status; // PAYMENT_SUCCEEDED or PAYMENT_FAILED
    }
}
