package com.ashadkhan.wallet.transfer;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import com.ashadkhan.wallet.common.LockMode;
import com.ashadkhan.wallet.common.RetryingTransactionExecutor;
import com.ashadkhan.wallet.idempotency.IdempotencyKeys;
import com.ashadkhan.wallet.ledger.Account;
import com.ashadkhan.wallet.ledger.AccountRepository;
import com.ashadkhan.wallet.ledger.LedgerService;
import com.ashadkhan.wallet.ledger.LedgerTransaction;
import com.ashadkhan.wallet.ledger.LedgerTransactionRepository;
import com.ashadkhan.wallet.ledger.Posting;
import com.ashadkhan.wallet.ledger.TransactionType;
import com.ashadkhan.wallet.outbox.OutboxWriter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Wallet-to-wallet transfers.
 *
 * <p>Each transfer gets a ledger reference built from the caller and their Idempotency-Key. The
 * reference is unique in the database, which is the last line of defence against double charges:
 * even if the idempotency store lost its record, the same request can only ever be posted once.
 */
@Service
public class TransferService {

    private final AccountRepository accounts;
    private final LedgerTransactionRepository transactions;
    private final LedgerService ledger;
    private final RetryingTransactionExecutor retryingTx;
    private final OutboxWriter outbox;
    private final TransactionTemplate primaryTx;

    public TransferService(AccountRepository accounts, LedgerTransactionRepository transactions, LedgerService ledger,
                           RetryingTransactionExecutor retryingTx, OutboxWriter outbox,
                           PlatformTransactionManager transactionManager) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.ledger = ledger;
        this.retryingTx = retryingTx;
        this.outbox = outbox;
        // Not read-only on purpose: read-only transactions may be routed to a lagging replica, and
        // this read must see a transfer that another request committed a moment ago.
        this.primaryTx = new TransactionTemplate(transactionManager);
    }

    /** Not @Transactional: each retry attempt needs its own transaction (see RetryingTransactionExecutor). */
    public TransferResponse transfer(long customerId, String idempotencyKey, TransferRequest request) {
        IdempotencyKeys.requireValid(idempotencyKey);
        if (request.fromWalletId().equals(request.toWalletId())) {
            throw new ApiException(ErrorCode.SAME_WALLET, "Cannot transfer to the same wallet");
        }
        String reference = "TRF:" + customerId + ":" + idempotencyKey;
        try {
            return retryingTx.execute(lockMode -> transactions.findByReference(reference)
                    .map(TransferResponse::from)              // already posted: return it, never post twice
                    .orElseGet(() -> post(customerId, reference, request, lockMode)));
        } catch (DataIntegrityViolationException e) {
            // A concurrent request with the same reference committed first; return its result.
            return primaryTx.execute(status -> transactions.findByReference(reference).map(TransferResponse::from))
                    .orElseThrow(() -> e);
        }
    }

    @Transactional(readOnly = true)
    public TransferResponse get(long customerId, long transferId) {
        TransferResponse transfer = transactions.findById(transferId)
                .filter(transaction -> transaction.getType() == TransactionType.TRANSFER)
                .map(TransferResponse::from)
                .orElseThrow(() -> transferNotFound(transferId));
        if (!ownsWallet(customerId, transfer.fromWalletId()) && !ownsWallet(customerId, transfer.toWalletId())) {
            throw transferNotFound(transferId);
        }
        return transfer;
    }

    private TransferResponse post(long customerId, String reference, TransferRequest request, LockMode lockMode) {
        Account from = accounts.findById(request.fromWalletId())
                .filter(account -> account.isWallet() && account.isOwnedBy(customerId))
                .orElseThrow(() -> walletNotFound(request.fromWalletId()));
        Account to = accounts.findById(request.toWalletId())
                .filter(Account::isWallet)
                .orElseThrow(() -> walletNotFound(request.toWalletId()));

        LedgerTransaction transaction = ledger.post(new Posting(TransactionType.TRANSFER, reference,
                from.getId(), to.getId(), request.amount(), request.currency(), request.note()), lockMode);
        // Same database transaction as the ledger entries: the event exists only if the money moved.
        outbox.append("transfer", transaction.getId(), TransferCompletedEvent.TYPE, new TransferCompletedEvent(
                transaction.getId(), from.getId(), from.getCustomerId(), from.getBalance(),
                to.getId(), to.getCustomerId(), request.amount(), request.currency(), transaction.getCreatedAt()));
        return TransferResponse.from(transaction);
    }

    private boolean ownsWallet(long customerId, long walletId) {
        return accounts.findById(walletId).map(account -> account.isOwnedBy(customerId)).orElse(false);
    }

    private static ApiException walletNotFound(long walletId) {
        return new ApiException(ErrorCode.WALLET_NOT_FOUND, "Wallet " + walletId + " not found");
    }

    private static ApiException transferNotFound(long transferId) {
        return new ApiException(ErrorCode.TRANSFER_NOT_FOUND, "Transfer " + transferId + " not found");
    }
}
