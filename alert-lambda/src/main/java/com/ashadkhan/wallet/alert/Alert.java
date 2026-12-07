package com.ashadkhan.wallet.alert;

/**
 * A notification for one customer: an alert ({@link AlertRules}) or a receipt ({@link ReceiptRules}).
 *
 * @param eventId    the event that raised it, for tracing
 * @param customerId whom it concerns, e.g. the sender or the recipient of a transfer, or the payer of a payment
 */
public record Alert(AlertType type, String eventId, long customerId, String message) {
}
