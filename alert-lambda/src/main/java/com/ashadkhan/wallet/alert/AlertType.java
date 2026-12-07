package com.ashadkhan.wallet.alert;

public enum AlertType {
    /** To the sender: a transfer at or above the large-transfer threshold. */
    LARGE_TRANSFER,
    /** To the sender: this transfer took the wallet below the low-balance threshold. */
    LOW_BALANCE,
    /** To operations: the network authorised a payment that the ledger then refused; reverse the authorisation. */
    REVERSAL_NEEDED,

    // Receipts (ReceiptRules): one for every completed money movement.

    /** To the sender of a transfer. */
    TRANSFER_RECEIPT,
    /** To the recipient of a transfer. */
    MONEY_RECEIVED,
    /** To the payer of a SUCCEEDED payment. */
    PAYMENT_RECEIPT,
    /** To the customer whose payment was refunded. */
    REFUND_RECEIPT
}
