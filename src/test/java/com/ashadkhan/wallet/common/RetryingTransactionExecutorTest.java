package com.ashadkhan.wallet.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

class RetryingTransactionExecutorTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final RetryingTransactionExecutor executor = new RetryingTransactionExecutor(new NoOpTransactionManager(), registry, 4);

    @Test
    void reRunsTheWorkAfterAnOptimisticLockConflict() {
        AtomicInteger attempts = new AtomicInteger();

        String result = executor.execute(() -> {
            if (attempts.incrementAndGet() < 3) {
                throw new ObjectOptimisticLockingFailureException("Account", 1L);
            }
            return "posted";
        });

        assertThat(result).isEqualTo("posted");
        assertThat(attempts).hasValue(3);
        assertThat(registry.get("wallet.ledger.optimistic_lock_conflicts").counter().count()).isEqualTo(2);
    }

    @Test
    void givesUpWithConflictErrorAfterMaxAttempts() {
        AtomicInteger attempts = new AtomicInteger();

        assertThatThrownBy(() -> executor.execute(() -> {
            attempts.incrementAndGet();
            throw new ObjectOptimisticLockingFailureException("Account", 1L);
        }))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).code())
                .isEqualTo(ErrorCode.CONCURRENT_UPDATE);
        assertThat(attempts).hasValue(4);
    }

    @Test
    void escalatesToRowLocksAfterRepeatedConflicts() {
        List<LockMode> modes = new ArrayList<>();

        executor.execute(lockMode -> {
            modes.add(lockMode);
            if (modes.size() < 4) {
                throw new ObjectOptimisticLockingFailureException("Account", 1L);
            }
            return "posted";
        });

        assertThat(modes).containsExactly(LockMode.OPTIMISTIC, LockMode.OPTIMISTIC, LockMode.OPTIMISTIC,
                LockMode.PESSIMISTIC);
    }

    @Test
    void businessErrorsAreNotRetried() {
        AtomicInteger attempts = new AtomicInteger();

        assertThatThrownBy(() -> executor.execute(() -> {
            attempts.incrementAndGet();
            throw new ApiException(ErrorCode.INSUFFICIENT_FUNDS, "no money");
        })).isInstanceOf(ApiException.class);
        assertThat(attempts).hasValue(1);
    }

    /** Transaction manager that only tracks begin/commit/rollback calls. */
    private static final class NoOpTransactionManager extends AbstractPlatformTransactionManager {
        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }
    }
}
