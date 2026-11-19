package com.ashadkhan.wallet.card;

import java.time.YearMonth;

/** Decrypted card data. Exists in memory only while a payment is being authorised. */
public record CardDetails(String number, int expiryMonth, int expiryYear, String holderName) {

    public String last4() {
        return CardNumbers.last4(number);
    }

    public CardBrand brand() {
        return CardBrand.detect(number);
    }

    /** A card is valid until the end of its expiry month. */
    public boolean isExpiredAt(YearMonth month) {
        return YearMonth.of(expiryYear, expiryMonth).isBefore(month);
    }

    /** Never let a card number reach a log line. */
    @Override
    public String toString() {
        return "CardDetails[" + brand() + " ****" + last4() + "]";
    }
}
