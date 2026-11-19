package com.ashadkhan.wallet.ledger;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerTransactionRepository extends JpaRepository<LedgerTransaction, Long> {

    /** Uses the unique index uk_ledger_transactions_reference. */
    Optional<LedgerTransaction> findByReference(String reference);
}
