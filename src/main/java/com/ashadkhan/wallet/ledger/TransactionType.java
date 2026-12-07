package com.ashadkhan.wallet.ledger;

public enum TransactionType {
    /** Wallet to wallet (P2P). */
    TRANSFER,
    /** Money into a wallet from UPI, a card or another wallet (top-ups and merchant payments). */
    PAYMENT,
    /** Reverses all or part of a PAYMENT, after a human operator approved it (see the refund package). */
    REFUND
}
