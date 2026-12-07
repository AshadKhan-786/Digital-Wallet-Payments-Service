package com.ashadkhan.wallet.refund;

/** PENDING_APPROVAL -> COMPLETED (approved and posted to the ledger) or PENDING_APPROVAL -> REJECTED. */
public enum RefundStatus {
    PENDING_APPROVAL,
    COMPLETED,
    REJECTED
}
