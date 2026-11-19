package com.ashadkhan.wallet.ledger;

public enum AccountType {

    /** A customer's wallet: money we owe the customer. Never allowed below zero. */
    WALLET(false),

    /**
     * An internal account that mirrors money outside the ledger, e.g. the UPI settlement account that
     * is debited when a customer tops up through UPI. It may go negative.
     */
    SYSTEM(true);

    private final boolean mayGoNegative;

    AccountType(boolean mayGoNegative) {
        this.mayGoNegative = mayGoNegative;
    }

    public boolean mayGoNegative() {
        return mayGoNegative;
    }
}
