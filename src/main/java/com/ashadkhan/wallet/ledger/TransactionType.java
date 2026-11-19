package com.ashadkhan.wallet.ledger;

public enum TransactionType {
    /** Wallet to wallet (P2P). */
    TRANSFER,
    /** Money into a wallet from UPI, a card or another wallet (top-ups and merchant payments). */
    PAYMENT
}
