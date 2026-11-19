package com.ashadkhan.wallet.payment;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Pays {@code amount} into {@code destinationWalletId}: the payer's own wallet (a top-up) or a
 * merchant's wallet. Which optional field is required depends on the method:
 * WALLET needs sourceWalletId, UPI needs upiId, CARD needs cardId and cvv.
 */
public record PaymentRequest(
        @NotNull PaymentMethod method,
        @NotNull @DecimalMin("0.01") @Digits(integer = 15, fraction = 2) BigDecimal amount,
        @NotBlank @Pattern(regexp = "[A-Z]{3}", message = "must be an ISO-4217 code such as INR") String currency,
        @NotNull @Positive Long destinationWalletId,
        @Positive Long sourceWalletId,
        @Size(max = 255) String upiId,
        @Positive Long cardId,
        @Pattern(regexp = "[0-9]{3,4}", message = "must be 3 or 4 digits") String cvv,
        @Size(max = 140) String description) {

    /**
     * The request minus the CVV, for the idempotency fingerprint. Card rules forbid keeping the CVV
     * after authorisation in any form; even a hash of 3 digits is trivially reversible.
     */
    public PaymentRequest withoutSecrets() {
        return new PaymentRequest(method, amount, currency, destinationWalletId, sourceWalletId, upiId, cardId,
                null, description);
    }

    @Override
    public String toString() {
        return "PaymentRequest[method=" + method + ", amount=" + amount + " " + currency
                + ", destinationWalletId=" + destinationWalletId + ", cvv=" + (cvv == null ? "null" : "***") + "]";
    }
}
