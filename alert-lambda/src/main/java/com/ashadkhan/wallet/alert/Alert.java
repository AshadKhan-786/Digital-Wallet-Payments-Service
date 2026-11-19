package com.ashadkhan.wallet.alert;

/**
 * @param eventId    the event that raised the alert, for tracing
 * @param customerId whom it concerns: the sender of a transfer, or the payer of a failed payment
 */
public record Alert(AlertType type, String eventId, long customerId, String message) {
}
