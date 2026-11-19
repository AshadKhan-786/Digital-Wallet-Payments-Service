package com.ashadkhan.wallet.outbox;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.MessageAttributeValue;
import software.amazon.awssdk.services.sns.model.PublishRequest;
import software.amazon.awssdk.services.sns.model.PublishResponse;

/**
 * Publishes outbox events to an SNS topic (wallet.events.publisher=sns). The topic fans out to one
 * SQS queue per consumer (alerts, analytics), so adding a consumer needs no change here.
 *
 * <p>The message body is the event's JSON payload, unchanged. The metadata travels as message
 * attributes, so subscribers can filter on {@code eventType} with an SNS filter policy and drop
 * duplicates by {@code eventId} without parsing the body. Errors propagate: the relay records the
 * failure and retries the event with backoff.
 */
@Component
@ConditionalOnProperty(name = "wallet.events.publisher", havingValue = "sns")
public class SnsEventPublisher implements EventPublisher {

    private static final Logger log = LoggerFactory.getLogger(SnsEventPublisher.class);

    private final SnsClient sns;
    private final String topicArn;

    public SnsEventPublisher(SnsClient sns, @Value("${wallet.events.sns.topic-arn:}") String topicArn) {
        Assert.hasText(topicArn, "wallet.events.sns.topic-arn must be set when wallet.events.publisher=sns");
        this.sns = sns;
        this.topicArn = topicArn;
    }

    @Override
    public void publish(OutboxEvent event) {
        PublishResponse response = sns.publish(PublishRequest.builder()
                .topicArn(topicArn)
                .message(event.getPayload())
                .messageAttributes(Map.of(
                        "eventType", attribute(event.getEventType()),
                        "aggregateType", attribute(event.getAggregateType()),
                        "eventId", attribute(String.valueOf(event.getId()))))
                .build());
        log.debug("Published event {} as SNS message {}", event.getId(), response.messageId());
    }

    private static MessageAttributeValue attribute(String value) {
        return MessageAttributeValue.builder().dataType("String").stringValue(value).build();
    }
}
