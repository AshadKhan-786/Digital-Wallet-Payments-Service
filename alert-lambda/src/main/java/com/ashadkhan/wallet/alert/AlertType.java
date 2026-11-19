package com.ashadkhan.wallet.alert;

public enum AlertType {
    /** To the sender: a transfer at or above the large-transfer threshold. */
    LARGE_TRANSFER,
    /** To the sender: this transfer took the wallet below the low-balance threshold. */
    LOW_BALANCE,
    /** To operations: the network authorised a payment that the ledger then refused; reverse the authorisation. */
    REVERSAL_NEEDED
}
