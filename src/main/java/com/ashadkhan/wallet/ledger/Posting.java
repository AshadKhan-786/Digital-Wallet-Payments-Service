package com.ashadkhan.wallet.ledger;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Instruction to move {@code amount} from {@code debitAccountId} to {@code creditAccountId} as one
 * balanced ledger transaction. {@code reference} must be unique per business request (it is what
 * makes posting exactly-once).
 */
public record Posting(TransactionType type,
                      String reference,
                      long debitAccountId,
                      long creditAccountId,
                      BigDecimal amount,
                      String currency,
                      String description) {

    public Posting {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
        if (amount.signum() <= 0 || amount.scale() > 2) {
            throw new IllegalArgumentException("Amount must be positive with at most 2 decimals: " + amount);
        }
        if (debitAccountId == creditAccountId) {
            throw new IllegalArgumentException("Debit and credit account must differ");
        }
    }
}
