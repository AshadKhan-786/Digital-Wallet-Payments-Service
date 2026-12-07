package com.ashadkhan.wallet.ledger;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    /**
     * One page of a wallet statement, newest first. Served by the index
     * idx_ledger_entries_account_created (account_id, created_at). Returns a {@link Slice}, not a
     * Page, so no COUNT(*) query runs over the wallet's whole history.
     */
    @Query("""
            select e from LedgerEntry e join fetch e.transaction
            where e.accountId = :accountId and e.createdAt >= :from and e.createdAt < :to
            order by e.createdAt desc, e.id desc
            """)
    Slice<LedgerEntry> findStatement(@Param("accountId") long accountId,
                                     @Param("from") Instant from,
                                     @Param("to") Instant to,
                                     Pageable pageable);

    /** The latest entries of an account, newest first (the payments-ops agent's transaction history). */
    @Query("""
            select e from LedgerEntry e join fetch e.transaction
            where e.accountId = :accountId
            order by e.createdAt desc, e.id desc
            """)
    List<LedgerEntry> findLatest(@Param("accountId") long accountId, Pageable pageable);

    // ---- Integrity checks (full scans: run them on a schedule against a read replica) ----

    /** Total credits minus total debits over the whole ledger. Double-entry means this is always 0. */
    @Query(value = """
            SELECT COALESCE(SUM(CASE WHEN direction = 'CREDIT' THEN amount ELSE -amount END), 0)
            FROM ledger_entries
            """, nativeQuery = true)
    BigDecimal netSum();

    /** Accounts whose stored balance differs from the sum of their entries. */
    @Query(value = """
            SELECT a.id
            FROM accounts a
            LEFT JOIN ledger_entries e ON e.account_id = a.id
            GROUP BY a.id, a.balance
            HAVING a.balance <> COALESCE(SUM(CASE WHEN e.direction = 'CREDIT' THEN e.amount ELSE -e.amount END), 0)
            """, nativeQuery = true)
    List<Long> findAccountsWithBalanceMismatch();

    /** Transactions whose own entries do not cancel out. */
    @Query(value = """
            SELECT transaction_id
            FROM ledger_entries
            GROUP BY transaction_id
            HAVING SUM(CASE WHEN direction = 'CREDIT' THEN amount ELSE -amount END) <> 0
            """, nativeQuery = true)
    List<Long> findUnbalancedTransactions();
}
