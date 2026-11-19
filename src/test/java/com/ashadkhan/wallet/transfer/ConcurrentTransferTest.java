package com.ashadkhan.wallet.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import com.ashadkhan.wallet.support.IntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Many transfers at the same instant against the same few wallets. Optimistic locking must make
 * every conflicting transaction retry instead of overwriting another's balance (a lost update).
 */
class ConcurrentTransferTest extends IntegrationTest {

    private static final int THREADS = 32;

    @Autowired
    private TransferService transferService;
    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    void hundredParallelTransfersLoseNoUpdatesAndKeepTheLedgerBalanced() throws Exception {
        int walletCount = 10;
        BigDecimal initial = new BigDecimal("1000.00");
        long[] owners = new long[walletCount];
        long[] wallets = new long[walletCount];
        for (int i = 0; i < walletCount; i++) {
            owners[i] = newCustomer();
            wallets[i] = openWallet(owners[i]);
            fund(wallets[i], initial.toPlainString());
        }

        // 100 transfers between random pairs, with amounts 0.01..50.00 (fixed seed: reproducible).
        Random random = new Random(42);
        List<int[]> pairs = new ArrayList<>();
        List<BigDecimal> amounts = new ArrayList<>();
        BigDecimal[] expected = new BigDecimal[walletCount];
        java.util.Arrays.fill(expected, initial);
        for (int n = 0; n < 100; n++) {
            int from = random.nextInt(walletCount);
            int to = (from + 1 + random.nextInt(walletCount - 1)) % walletCount;
            BigDecimal amount = BigDecimal.valueOf(random.nextInt(5000) + 1, 2);
            pairs.add(new int[] {from, to});
            amounts.add(amount);
            expected[from] = expected[from].subtract(amount); // independent oracle for the final balances
            expected[to] = expected[to].add(amount);
        }

        double conflictsBefore = conflicts();
        List<Callable<TransferResponse>> tasks = new ArrayList<>();
        for (int n = 0; n < 100; n++) {
            int[] pair = pairs.get(n);
            BigDecimal amount = amounts.get(n);
            tasks.add(() -> transferService.transfer(owners[pair[0]], UUID.randomUUID().toString(),
                    new TransferRequest(wallets[pair[0]], wallets[pair[1]], amount, "INR", "load")));
        }
        List<TransferResponse> results = runAllAtOnce(tasks);

        assertThat(results).hasSize(100);
        assertThat(results.stream().map(TransferResponse::transferId).distinct()).hasSize(100);
        BigDecimal total = BigDecimal.ZERO;
        for (int i = 0; i < walletCount; i++) {
            assertThat(balance(wallets[i])).as("wallet %d", i).isEqualByComparingTo(expected[i]);
            total = total.add(balance(wallets[i]));
        }
        assertThat(total).isEqualByComparingTo(initial.multiply(BigDecimal.valueOf(walletCount)));
        assertLedgerBalanced();

        System.out.printf("[concurrency] 100 parallel transfers on %d wallets, %d threads: %.0f optimistic-lock "
                + "conflicts retried, 0 lost updates, ledger balanced%n", walletCount, THREADS, conflicts() - conflictsBefore);
    }

    @Test
    void hotWalletIsNeverOverdrawn() throws Exception {
        long payer = newCustomer();
        long payerWallet = openWallet(payer);
        long payeeWallet = openWallet(newCustomer());
        fund(payerWallet, "50.00");
        double conflictsBefore = conflicts();

        List<Callable<Object>> tasks = new ArrayList<>();
        for (int n = 0; n < 100; n++) {
            tasks.add(() -> {
                try {
                    return transferService.transfer(payer, UUID.randomUUID().toString(),
                            new TransferRequest(payerWallet, payeeWallet, new BigDecimal("1.00"), "INR", "hot"));
                } catch (ApiException e) {
                    return e.code();
                }
            });
        }
        List<Object> outcomes = runAllAtOnce(tasks);

        long succeeded = outcomes.stream().filter(TransferResponse.class::isInstance).count();
        long rejected = outcomes.stream().filter(ErrorCode.INSUFFICIENT_FUNDS::equals).count();
        assertThat(succeeded).isEqualTo(50);
        assertThat(rejected).isEqualTo(50);
        assertThat(balance(payerWallet)).isEqualByComparingTo("0.00");
        assertThat(balance(payeeWallet)).isEqualByComparingTo("50.00");
        assertLedgerBalanced();

        System.out.printf("[concurrency] hot wallet: 100 parallel 1.00 debits from a 50.00 balance -> 50 succeeded, "
                + "50 INSUFFICIENT_FUNDS, never negative (%.0f conflicts retried)%n", conflicts() - conflictsBefore);
    }

    /** Starts every task at the same moment (after all threads are ready) and waits for all results. */
    private static <T> List<T> runAllAtOnce(List<Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private double conflicts() {
        return meterRegistry.get("wallet.ledger.optimistic_lock_conflicts").counter().count();
    }
}
