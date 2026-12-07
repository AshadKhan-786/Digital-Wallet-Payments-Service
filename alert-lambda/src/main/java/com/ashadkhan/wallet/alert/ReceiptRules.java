package com.ashadkhan.wallet.alert;

import java.math.BigDecimal;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Decides which receipts an event produces. Like {@link AlertRules} it is a pure function of the
 * event, so it is tested without any AWS service.
 * <ul>
 *   <li>{@code TRANSFER_COMPLETED}: TRANSFER_RECEIPT to the sender and MONEY_RECEIVED to the recipient;</li>
 *   <li>{@code PAYMENT_SUCCEEDED}: PAYMENT_RECEIPT to the payer (a FAILED payment gets no receipt);</li>
 *   <li>{@code REFUND_COMPLETED}: REFUND_RECEIPT to the customer who made the payment.</li>
 * </ul>
 * Receipts are sent after the money moved: the events come from the transactional outbox, so an
 * event exists only if its ledger transaction committed.
 */
final class ReceiptRules {

    List<Alert> decide(WalletEvent event) {
        return switch (event.eventType()) {
            case "TRANSFER_COMPLETED" -> transferReceipts(event);
            case "PAYMENT_SUCCEEDED" -> List.of(paymentReceipt(event));
            case "REFUND_COMPLETED" -> List.of(refundReceipt(event));
            default -> List.of();
        };
    }

    private static List<Alert> transferReceipts(WalletEvent event) {
        JsonNode transfer = event.payload();
        String money = money(transfer, "amount");
        long transferId = transfer.path("transferId").asLong();
        long fromWallet = transfer.path("fromWalletId").asLong();
        long toWallet = transfer.path("toWalletId").asLong();
        return List.of(
                new Alert(AlertType.TRANSFER_RECEIPT, event.eventId(), transfer.path("fromCustomerId").asLong(),
                        "Receipt: you sent %s from wallet %d to wallet %d (transfer %d). Balance: %s."
                                .formatted(money, fromWallet, toWallet, transferId, money(transfer, "fromBalanceAfter"))),
                new Alert(AlertType.MONEY_RECEIVED, event.eventId(), transfer.path("toCustomerId").asLong(),
                        "You received %s in wallet %d from wallet %d (transfer %d)."
                                .formatted(money, toWallet, fromWallet, transferId)));
    }

    private static Alert paymentReceipt(WalletEvent event) {
        JsonNode payment = event.payload();
        return new Alert(AlertType.PAYMENT_RECEIPT, event.eventId(), payment.path("payerCustomerId").asLong(),
                "Receipt: %s paid into wallet %d by %s (payment %d)."
                        .formatted(money(payment, "amount"), payment.path("destinationWalletId").asLong(),
                                payment.path("instrument").asText("unknown method"), payment.path("paymentId").asLong()));
    }

    private static Alert refundReceipt(WalletEvent event) {
        JsonNode refund = event.payload();
        return new Alert(AlertType.REFUND_RECEIPT, event.eventId(), refund.path("customerId").asLong(),
                "Your refund of %s for payment %d is complete (refund %d)."
                        .formatted(money(refund, "amount"), refund.path("paymentId").asLong(),
                                refund.path("refundId").asLong()));
    }

    /** "INR 120.50": the currency of the event and one of its amounts, every digit kept. */
    private static String money(JsonNode node, String field) {
        JsonNode currency = node.get("currency");
        JsonNode value = node.get(field);
        if (currency == null || !currency.isTextual()) {
            throw new IllegalArgumentException("Event field 'currency' is missing or not text");
        }
        if (value == null || !value.isNumber()) {
            throw new IllegalArgumentException("Event field '" + field + "' is missing or not a number");
        }
        BigDecimal amount = value.decimalValue();
        return currency.asText() + " " + amount.toPlainString();
    }
}
