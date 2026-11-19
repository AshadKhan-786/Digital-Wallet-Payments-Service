package com.ashadkhan.wallet.ledger;

import java.time.Clock;
import java.time.Instant;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import com.ashadkhan.wallet.common.LockMode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only way money moves. {@link #post} debits one account, credits another and writes both
 * entries, all inside the caller's database transaction: either everything commits or nothing does.
 */
@Service
public class LedgerService {

    private final AccountRepository accounts;
    private final LedgerTransactionRepository transactions;
    private final Clock clock;

    public LedgerService(AccountRepository accounts, LedgerTransactionRepository transactions, Clock clock) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public LedgerTransaction post(Posting posting) {
        return post(posting, LockMode.OPTIMISTIC);
    }

    /**
     * Posts a balanced two-entry transaction. MANDATORY propagation: it must join the caller's
     * transaction, so the caller's own writes (payment status, outbox event) commit atomically with it.
     *
     * @throws ApiException INSUFFICIENT_FUNDS, ACCOUNT_NOT_ACTIVE, CURRENCY_MISMATCH or WALLET_NOT_FOUND
     * @throws org.springframework.dao.ConcurrencyFailureException if another transaction updated one of
     *         the accounts first (the caller retries with fresh data)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public LedgerTransaction post(Posting posting, LockMode lockMode) {
        Account debit = load(posting.debitAccountId());
        Account credit = load(posting.creditAccountId());
        if (lockMode == LockMode.PESSIMISTIC) {
            // Lock both rows in primary-key order, so two transfers between the same wallets in
            // opposite directions can never wait for each other (no deadlock).
            boolean debitFirst = debit.getId() < credit.getId();
            accounts.lockForUpdate(debitFirst ? debit : credit);
            accounts.lockForUpdate(debitFirst ? credit : debit);
        }
        requireCurrency(debit, posting.currency());
        requireCurrency(credit, posting.currency());

        Instant now = clock.instant();
        debit.debit(posting.amount(), now);
        credit.credit(posting.amount(), now);

        // Flush now, before writing entries: the version-checked UPDATEs run first, so a lost race
        // fails fast, and every transaction takes its account row locks first and in primary-key
        // order (hibernate.order_updates), so two transfers between the same wallets cannot deadlock.
        accounts.flush();

        LedgerTransaction transaction = LedgerTransaction.of(posting, now);
        transaction.addEntry(debit, EntryDirection.DEBIT, posting.amount(), now);
        transaction.addEntry(credit, EntryDirection.CREDIT, posting.amount(), now);
        transaction.assertBalanced();
        return transactions.save(transaction);
    }

    private Account load(long accountId) {
        return accounts.findById(accountId)
                .orElseThrow(() -> new ApiException(ErrorCode.WALLET_NOT_FOUND, "Account " + accountId + " not found"));
    }

    private static void requireCurrency(Account account, String currency) {
        if (!account.getCurrency().equals(currency)) {
            throw new ApiException(ErrorCode.CURRENCY_MISMATCH,
                    "Account " + account.getId() + " holds " + account.getCurrency() + ", not " + currency);
        }
    }
}
