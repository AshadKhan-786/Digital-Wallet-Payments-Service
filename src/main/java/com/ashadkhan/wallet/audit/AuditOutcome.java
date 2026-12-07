package com.ashadkhan.wallet.audit;

public enum AuditOutcome {
    /** The action completed. */
    OK,
    /** The action was refused or failed; nothing changed. */
    ERROR
}
