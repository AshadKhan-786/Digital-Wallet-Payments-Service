package com.ashadkhan.wallet.ledger;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Result of a ledger reconciliation.
 *
 * @param balanced                true when all three checks pass
 * @param netSum                  total credits minus total debits; must be 0
 * @param accountsWithMismatch    accounts whose stored balance differs from the sum of their entries
 * @param unbalancedTransactions  transactions whose own entries do not cancel out
 */
public record IntegrityReport(boolean balanced,
                              BigDecimal netSum,
                              List<Long> accountsWithMismatch,
                              List<Long> unbalancedTransactions,
                              Instant checkedAt) {
}
