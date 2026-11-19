package com.ashadkhan.wallet.ledger;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reconciliation: proves the ledger is consistent. Used by the tests, by the load test after it
 * finishes, and (in production) by a scheduled job whose result feeds a CloudWatch alarm.
 */
@Service
public class LedgerIntegrityService {

    private final LedgerEntryRepository entries;
    private final Clock clock;

    public LedgerIntegrityService(LedgerEntryRepository entries, Clock clock) {
        this.entries = entries;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public IntegrityReport check() {
        BigDecimal netSum = entries.netSum();
        List<Long> mismatched = entries.findAccountsWithBalanceMismatch();
        List<Long> unbalanced = entries.findUnbalancedTransactions();
        boolean balanced = netSum.signum() == 0 && mismatched.isEmpty() && unbalanced.isEmpty();
        return new IntegrityReport(balanced, netSum, mismatched, unbalanced, clock.instant());
    }
}
