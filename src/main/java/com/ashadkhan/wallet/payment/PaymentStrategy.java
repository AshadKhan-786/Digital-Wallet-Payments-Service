package com.ashadkhan.wallet.payment;

/**
 * Strategy pattern: one implementation per payment method. Everything that differs between UPI,
 * card and wallet payments lives behind this interface; everything that is the same (recording the
 * payment, posting to the ledger, storing the outcome) lives once in {@link PaymentService}.
 * Adding a method such as net banking means adding one class, without touching existing code.
 */
public interface PaymentStrategy {

    PaymentMethod method();

    /**
     * Step 1, before anything is recorded: check the method's own fields and that the instrument can
     * be used (UPI id well-formed, card exists and belongs to the payer, ...). No side effects.
     *
     * @return a masked description of the instrument for receipts, e.g. "card:VISA ****4242"
     * @throws com.ashadkhan.wallet.common.ApiException for invalid or unusable payment details
     */
    String validate(long payerId, PaymentRequest request);

    /**
     * Step 2, after the payment is recorded as PENDING: get the money authorised by the external
     * network, if there is one. Called outside any database transaction: a slow network call must
     * never hold database connections or row locks.
     *
     * @return the ledger account the payment will be debited from
     * @throws PaymentDeclinedException if the network declines
     */
    FundingSource authorize(long payerId, PaymentRequest request, String reference);
}
