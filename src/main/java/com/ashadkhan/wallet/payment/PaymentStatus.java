package com.ashadkhan.wallet.payment;

/** PENDING -> SUCCEEDED (posted to the ledger) or PENDING -> FAILED (declined or rejected). */
public enum PaymentStatus {
    PENDING,
    SUCCEEDED,
    FAILED
}
