package com.ashadkhan.wallet.alert;

import java.util.List;
import java.util.Map;

import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.amazonaws.services.lambda.runtime.events.SQSEvent.MessageAttribute;
import com.amazonaws.services.lambda.runtime.events.SQSEvent.SQSMessage;

/** SQS messages shaped like the wallet service's events, as the alerts queue receives them. */
final class Messages {

    private Messages() {
    }

    /** A TRANSFER_COMPLETED event body, exactly as the service serialises TransferCompletedEvent. */
    static String transfer(String amount, String fromBalanceAfter, String currency) {
        return """
                {"transferId":1234,"fromWalletId":7,"fromCustomerId":42,"fromBalanceAfter":%s,"toWalletId":9,\
                "toCustomerId":43,"amount":%s,"currency":"%s","occurredAt":"2026-11-19T10:15:30.123456Z"}"""
                .formatted(fromBalanceAfter, amount, currency);
    }

    /** A PAYMENT_FAILED event body (PaymentCompletedEvent); gatewayReference is a JSON value: "\"482913\"" or "null". */
    static String failedPayment(String gatewayReference) {
        return """
                {"paymentId":88,"status":"FAILED","method":"CARD","payerCustomerId":42,"destinationWalletId":7,\
                "amount":99.99,"currency":"INR","instrument":"card:VISA ****4242","gatewayReference":%s,\
                "failureReason":"Wallet 7 is not active","occurredAt":"2026-11-19T10:16:02.5Z"}"""
                .formatted(gatewayReference);
    }

    /** A PAYMENT_SUCCEEDED event body (PaymentCompletedEvent). */
    static String succeededPayment() {
        return """
                {"paymentId":89,"status":"SUCCEEDED","method":"UPI","payerCustomerId":42,"destinationWalletId":7,                "amount":250.00,"currency":"INR","instrument":"upi:a***@okbank","gatewayReference":"UPI123456",                "failureReason":null,"occurredAt":"2026-11-19T10:17:00Z"}""";
    }

    /** A REFUND_COMPLETED event body, exactly as the service serialises RefundCompletedEvent. */
    static String completedRefund() {
        return """
                {"refundId":3,"paymentId":89,"customerId":42,"walletId":7,"amount":100.00,"currency":"INR",                "approvedBy":"ops-priya","occurredAt":"2026-11-20T09:00:00Z"}""";
    }

    static SQSMessage message(String eventId, String eventType, String body) {
        SQSMessage message = new SQSMessage();
        message.setMessageId("msg-" + eventId);
        message.setBody(body);
        message.setMessageAttributes(Map.of(
                "eventId", attribute(eventId),
                "eventType", attribute(eventType),
                "aggregateType", attribute(eventType.split("_")[0].toLowerCase())));
        return message;
    }

    static WalletEvent event(String eventId, String eventType, String body) {
        return WalletEvent.from(message(eventId, eventType, body));
    }

    static SQSEvent batch(SQSMessage... messages) {
        SQSEvent batch = new SQSEvent();
        batch.setRecords(List.of(messages));
        return batch;
    }

    private static MessageAttribute attribute(String value) {
        MessageAttribute attribute = new MessageAttribute();
        attribute.setDataType("String");
        attribute.setStringValue(value);
        return attribute;
    }
}
