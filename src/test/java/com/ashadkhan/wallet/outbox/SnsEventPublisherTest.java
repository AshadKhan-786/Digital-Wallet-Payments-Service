package com.ashadkhan.wallet.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.MessageAttributeValue;
import software.amazon.awssdk.services.sns.model.PublishRequest;
import software.amazon.awssdk.services.sns.model.PublishResponse;
import software.amazon.awssdk.services.sns.model.SnsException;

class SnsEventPublisherTest {

    private static final String TOPIC = "arn:aws:sns:ap-south-1:111122223333:wallet-events";
    private static final String PAYLOAD = "{\"transferId\":1234,\"amount\":120.50,\"currency\":\"INR\"}";

    private final SnsClient sns = mock(SnsClient.class);
    private final SnsEventPublisher publisher = new SnsEventPublisher(sns, TOPIC);

    @Test
    void publishesThePayloadWithItsMetadataAsMessageAttributes() {
        when(sns.publish(any(PublishRequest.class))).thenReturn(PublishResponse.builder().messageId("m-1").build());

        publisher.publish(event(42L));

        ArgumentCaptor<PublishRequest> request = ArgumentCaptor.forClass(PublishRequest.class);
        verify(sns).publish(request.capture());
        assertThat(request.getValue().topicArn()).isEqualTo(TOPIC);
        assertThat(request.getValue().message()).isEqualTo(PAYLOAD); // body unchanged
        assertThat(request.getValue().messageAttributes()).isEqualTo(Map.of(
                "eventType", string("TRANSFER_COMPLETED"),
                "aggregateType", string("transfer"),
                "eventId", string("42"))); // what consumers deduplicate on
    }

    @Test
    void brokerErrorsPropagateSoTheRelayRetriesTheEvent() {
        when(sns.publish(any(PublishRequest.class)))
                .thenThrow(SnsException.builder().message("Service unavailable").statusCode(503).build());

        assertThatThrownBy(() -> publisher.publish(event(43L))).isInstanceOf(SnsException.class);
    }

    @Test
    void topicArnIsRequired() {
        assertThatThrownBy(() -> new SnsEventPublisher(sns, ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("wallet.events.sns.topic-arn");
    }

    private static OutboxEvent event(long id) {
        OutboxEvent event = OutboxEvent.pending("transfer", "1234", "TRANSFER_COMPLETED", PAYLOAD,
                Instant.parse("2026-11-19T10:00:00Z"));
        ReflectionTestUtils.setField(event, "id", id); // assigned by the database in real use
        return event;
    }

    private static MessageAttributeValue string(String value) {
        return MessageAttributeValue.builder().dataType("String").stringValue(value).build();
    }
}
