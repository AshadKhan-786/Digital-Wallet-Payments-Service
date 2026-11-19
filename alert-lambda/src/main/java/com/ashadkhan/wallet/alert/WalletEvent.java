package com.ashadkhan.wallet.alert;

import java.util.Map;

import com.amazonaws.services.lambda.runtime.events.SQSEvent.MessageAttribute;
import com.amazonaws.services.lambda.runtime.events.SQSEvent.SQSMessage;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.JsonNodeFeature;

/**
 * One event from the wallet service, as the alerts queue receives it from the SNS topic with raw
 * message delivery on: the body is the event's JSON, and the SNS message attributes arrive as SQS
 * message attributes.
 *
 * @param eventId   the outbox id; every redelivery of an event carries the same one
 * @param eventType e.g. TRANSFER_COMPLETED, PAYMENT_FAILED
 * @param payload   the event body. Fields are read one by one rather than mapped onto a copy of the
 *                  service's classes, so the service can add fields without breaking this consumer.
 */
record WalletEvent(String eventId, String eventType, JsonNode payload) {

    /**
     * Decimals are read as BigDecimal exactly as written: every digit (as doubles, large amounts would
     * lose their paise) and the trailing zeros (50000.00 stays 50000.00 rather than 5E+4).
     */
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .configure(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES, false);

    static WalletEvent from(SQSMessage message) {
        try {
            return new WalletEvent(attribute(message, "eventId"), attribute(message, "eventType"),
                    JSON.readTree(message.getBody()));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Message " + message.getMessageId() + " is not JSON", e);
        }
    }

    private static String attribute(SQSMessage message, String name) {
        Map<String, MessageAttribute> attributes = message.getMessageAttributes();
        MessageAttribute attribute = attributes == null ? null : attributes.get(name);
        if (attribute == null || attribute.getStringValue() == null) {
            throw new IllegalArgumentException("Message " + message.getMessageId() + " has no " + name
                    + " attribute (is raw message delivery enabled on the subscription?)");
        }
        return attribute.getStringValue();
    }
}
