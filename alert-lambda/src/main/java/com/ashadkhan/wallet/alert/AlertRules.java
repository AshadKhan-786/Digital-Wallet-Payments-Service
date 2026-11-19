package com.ashadkhan.wallet.alert;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Decides which alerts an event raises. A pure function of the event and the thresholds, so it is
 * tested without any AWS service.
 * <ul>
 *   <li>{@code TRANSFER_COMPLETED} with amount at or above the large-transfer threshold: LARGE_TRANSFER;</li>
 *   <li>{@code TRANSFER_COMPLETED} whose {@code fromBalanceAfter} fell below the low-balance threshold
 *       with this transfer: LOW_BALANCE (once, not again for every transfer while the balance stays low);</li>
 *   <li>{@code PAYMENT_FAILED} with a {@code gatewayReference}: REVERSAL_NEEDED. The network took the
 *       money but the ledger refused it. Without a reference it was a plain decline: no money moved.</li>
 * </ul>
 * Thresholds are per currency (50,000 means different things in INR and USD); a currency without a
 * threshold never triggers that rule. Amounts are BigDecimal throughout, never double.
 */
final class AlertRules {

    static final String DEFAULT_LARGE_TRANSFER = "INR=50000,USD=1000";
    static final String DEFAULT_LOW_BALANCE = "INR=500,USD=10";

    private final Map<String, BigDecimal> largeTransfer;
    private final Map<String, BigDecimal> lowBalance;

    AlertRules(Map<String, BigDecimal> largeTransfer, Map<String, BigDecimal> lowBalance) {
        this.largeTransfer = Map.copyOf(largeTransfer);
        this.lowBalance = Map.copyOf(lowBalance);
    }

    /** Thresholds from LARGE_TRANSFER_THRESHOLDS and LOW_BALANCE_THRESHOLDS, e.g. "INR=50000,USD=1000". */
    static AlertRules fromEnvironment(Map<String, String> env) {
        return new AlertRules(
                thresholds(env.getOrDefault("LARGE_TRANSFER_THRESHOLDS", DEFAULT_LARGE_TRANSFER)),
                thresholds(env.getOrDefault("LOW_BALANCE_THRESHOLDS", DEFAULT_LOW_BALANCE)));
    }

    List<Alert> decide(WalletEvent event) {
        return switch (event.eventType()) {
            case "TRANSFER_COMPLETED" -> transferAlerts(event);
            case "PAYMENT_FAILED" -> paymentFailedAlerts(event);
            default -> List.of(); // e.g. PAYMENT_SUCCEEDED: nothing to alert on
        };
    }

    private List<Alert> transferAlerts(WalletEvent event) {
        JsonNode transfer = event.payload();
        String currency = text(transfer, "currency");
        BigDecimal amount = decimal(transfer, "amount");
        BigDecimal balanceAfter = decimal(transfer, "fromBalanceAfter");
        long sender = transfer.path("fromCustomerId").asLong();
        long wallet = transfer.path("fromWalletId").asLong();

        List<Alert> alerts = new ArrayList<>();
        BigDecimal large = largeTransfer.get(currency);
        if (large != null && amount.compareTo(large) >= 0) {
            alerts.add(new Alert(AlertType.LARGE_TRANSFER, event.eventId(), sender,
                    "%s %s was sent from wallet %d".formatted(currency, amount.toPlainString(), wallet)));
        }
        BigDecimal low = lowBalance.get(currency);
        BigDecimal balanceBefore = balanceAfter.add(amount);
        if (low != null && balanceAfter.compareTo(low) < 0 && balanceBefore.compareTo(low) >= 0) {
            alerts.add(new Alert(AlertType.LOW_BALANCE, event.eventId(), sender,
                    "Wallet %d balance is down to %s %s".formatted(wallet, currency, balanceAfter.toPlainString())));
        }
        return alerts;
    }

    private List<Alert> paymentFailedAlerts(WalletEvent event) {
        JsonNode payment = event.payload();
        if (!payment.hasNonNull("gatewayReference")) {
            return List.of(); // declined by the network: nothing was taken, and the payer already saw FAILED
        }
        return List.of(new Alert(AlertType.REVERSAL_NEEDED, event.eventId(), payment.path("payerCustomerId").asLong(),
                "Payment %d: %s authorised %s %s (reference %s) but it was not posted (%s). Reverse the authorisation."
                        .formatted(payment.path("paymentId").asLong(), text(payment, "method"), text(payment, "currency"),
                                decimal(payment, "amount").toPlainString(), text(payment, "gatewayReference"),
                                payment.path("failureReason").asText("no reason given"))));
    }

    static Map<String, BigDecimal> thresholds(String spec) {
        Map<String, BigDecimal> thresholds = new HashMap<>();
        for (String entry : spec.split(",")) {
            if (entry.isBlank()) {
                continue;
            }
            String[] currencyAndAmount = entry.split("=");
            if (currencyAndAmount.length != 2) {
                throw new IllegalArgumentException("Threshold '" + entry + "' is not CURRENCY=AMOUNT");
            }
            thresholds.put(currencyAndAmount[0].trim(), new BigDecimal(currencyAndAmount[1].trim()));
        }
        return thresholds;
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isNumber()) {
            throw new IllegalArgumentException("Event field '" + field + "' is missing or not a number");
        }
        return value.decimalValue();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual()) {
            throw new IllegalArgumentException("Event field '" + field + "' is missing or not text");
        }
        return value.asText();
    }
}
