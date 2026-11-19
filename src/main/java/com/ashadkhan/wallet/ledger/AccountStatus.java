package com.ashadkhan.wallet.ledger;

public enum AccountStatus {
    ACTIVE,
    /** Blocked, e.g. for a compliance review: no money may move in or out. */
    FROZEN,
    CLOSED
}
