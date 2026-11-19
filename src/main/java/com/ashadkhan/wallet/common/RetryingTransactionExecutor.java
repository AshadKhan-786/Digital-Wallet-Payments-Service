package com.ashadkhan.wallet.common;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.function.Supplier;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs a unit of work in a fresh database transaction and re-runs it when it loses a race.
 *
 * <p>Accounts use optimistic locking: an UPDATE only succeeds if the row's version is still the one
 * we read. When two transfers touch the same wallet at once, one commits and the other fails with a
 * {@link ConcurrencyFailureException}. Nothing was written (the transaction rolled back), so the
 * safe reaction is to start again with fresh data, after a random pause (exponential backoff with
 * full jitter) so the competitors spread out instead of colliding again.
 *
 * <p>Hot accounts: if many requests hit one wallet (or a settlement account) at the same moment,
 * pure optimistic retries waste work and can starve a request. After {@value #OPTIMISTIC_ATTEMPTS}
 * lost races the work is re-run with {@link LockMode#PESSIMISTIC}: it locks the rows first and waits
 * its turn, so it cannot lose again.
 */
@Component
public class RetryingTransactionExecutor {

    static final int OPTIMISTIC_ATTEMPTS = 3;
    private static final long BASE_BACKOFF_MS = 5;
    private static final long MAX_BACKOFF_MS = 100;

    private final TransactionTemplate transactionTemplate;
    private final int maxAttempts;
    private final Counter conflicts;

    public RetryingTransactionExecutor(PlatformTransactionManager transactionManager,
                                       MeterRegistry meterRegistry,
                                       @Value("${wallet.retry.max-attempts:10}") int maxAttempts) {
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.maxAttempts = maxAttempts;
        this.conflicts = Counter.builder("wallet.ledger.optimistic_lock_conflicts")
                .description("Transactions re-run after losing a race for an account row")
                .register(meterRegistry);
    }

    /** For work that does not move money (no account rows to lock). */
    public <T> T execute(Supplier<T> work) {
        return execute(lockMode -> work.get());
    }

    /** For money movements: the work receives the lock mode to use for this attempt. */
    public <T> T execute(Function<LockMode, T> work) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            // Retrying inside an outer transaction would reuse its (now stale) persistence context.
            throw new IllegalStateException("RetryingTransactionExecutor must be called outside a transaction");
        }
        for (int attempt = 1; ; attempt++) {
            LockMode lockMode = attempt <= OPTIMISTIC_ATTEMPTS ? LockMode.OPTIMISTIC : LockMode.PESSIMISTIC;
            try {
                return transactionTemplate.execute(status -> work.apply(lockMode));
            } catch (ConcurrencyFailureException e) {
                conflicts.increment();
                if (attempt >= maxAttempts) {
                    throw new ApiException(ErrorCode.CONCURRENT_UPDATE,
                            "The wallet is busy with other requests, please retry");
                }
                backOff(attempt);
            }
        }
    }

    private static void backOff(int attempt) {
        long ceiling = Math.min(MAX_BACKOFF_MS, BASE_BACKOFF_MS << Math.min(attempt, 10));
        try {
            Thread.sleep(ThreadLocalRandom.current().nextLong(ceiling + 1));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(ErrorCode.CONCURRENT_UPDATE, "Interrupted while waiting to retry");
        }
    }
}
