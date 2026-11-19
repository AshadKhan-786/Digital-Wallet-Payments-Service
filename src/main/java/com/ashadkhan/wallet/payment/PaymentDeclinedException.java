package com.ashadkhan.wallet.payment;

/**
 * The external network said no. Not an API error: the payment is recorded as FAILED and returned
 * to the client like any other outcome.
 */
public class PaymentDeclinedException extends RuntimeException {

    public PaymentDeclinedException(String reason) {
        super(reason);
    }
}
