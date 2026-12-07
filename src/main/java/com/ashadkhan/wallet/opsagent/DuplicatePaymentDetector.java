package com.ashadkhan.wallet.opsagent;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.ashadkhan.wallet.opsagent.OpsViews.DuplicateGroup;
import com.ashadkhan.wallet.payment.Payment;
import com.ashadkhan.wallet.payment.PaymentMethod;
import com.ashadkhan.wallet.payment.PaymentStatus;

/**
 * Finds payments that look like one purchase charged more than once. Idempotency keys already stop
 * a retried request from charging twice; what they cannot stop is a client that sends the same
 * payment again with a new key (a double tap, an app restart). Those show up as SUCCEEDED payments
 * with the same destination, method, instrument, amount and currency, close together in time.
 * A pure function of the payments, so it is unit-tested on its own.
 */
final class DuplicatePaymentDetector {

    private static final Comparator<Payment> BY_TIME =
            Comparator.comparing(Payment::getCreatedAt).thenComparing(Payment::getId);

    private DuplicatePaymentDetector() {
    }

    /**
     * @param payments one customer's payments, in any order
     * @param window   the most time between two consecutive payments for them to count as a possible duplicate
     */
    static List<DuplicateGroup> find(List<Payment> payments, Duration window) {
        Map<Key, List<Payment>> bySignature = new LinkedHashMap<>();
        payments.stream()
                .filter(payment -> payment.getStatus() == PaymentStatus.SUCCEEDED)
                .sorted(BY_TIME)
                .forEach(payment -> bySignature.computeIfAbsent(Key.of(payment), k -> new ArrayList<>()).add(payment));

        List<List<Payment>> runs = new ArrayList<>();
        for (List<Payment> same : bySignature.values()) {
            List<Payment> run = new ArrayList<>();
            for (Payment payment : same) {
                Payment previous = run.isEmpty() ? null : run.get(run.size() - 1);
                if (previous != null
                        && Duration.between(previous.getCreatedAt(), payment.getCreatedAt()).compareTo(window) > 0) {
                    runs.add(run);
                    run = new ArrayList<>();
                }
                run.add(payment);
            }
            runs.add(run);
        }
        return runs.stream()
                .filter(run -> run.size() >= 2)
                .sorted(Comparator.comparing(run -> run.get(0), BY_TIME))
                .map(DuplicatePaymentDetector::group)
                .toList();
    }

    private static DuplicateGroup group(List<Payment> run) {
        Payment first = run.get(0);
        Payment last = run.get(run.size() - 1);
        long seconds = Duration.between(first.getCreatedAt(), last.getCreatedAt()).toSeconds();
        String explanation = ("%d payments of %s %s into wallet %d by %s within %d seconds, each with a different "
                + "Idempotency-Key. If the customer meant to pay once, all but the first are candidates for a refund.")
                .formatted(run.size(), first.getCurrency(), first.getAmount().toPlainString(),
                        first.getDestinationWalletId(), first.getInstrument(), seconds);
        return new DuplicateGroup(run.stream().map(Payment::getId).toList(), first.getDestinationWalletId(),
                first.getMethod(), first.getInstrument(), first.getAmount(), first.getCurrency(),
                first.getCreatedAt().toString(), last.getCreatedAt().toString(), explanation);
    }

    /** Amount compared by value (250.0 and 250.00 are the same payment). */
    private record Key(long walletId, PaymentMethod method, String instrument, BigDecimal amount, String currency) {

        static Key of(Payment payment) {
            return new Key(payment.getDestinationWalletId(), payment.getMethod(), payment.getInstrument(),
                    payment.getAmount().stripTrailingZeros(), payment.getCurrency());
        }
    }
}
