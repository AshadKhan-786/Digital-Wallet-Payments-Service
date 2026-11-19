package com.ashadkhan.wallet.payment;

public enum PaymentMethod {
    /** Collect request to the payer's bank over the UPI network (INR only). */
    UPI,
    /** A card saved in the vault, authorised with the card gateway. */
    CARD,
    /** Another wallet of the payer: money moves inside our own ledger. */
    WALLET
}
