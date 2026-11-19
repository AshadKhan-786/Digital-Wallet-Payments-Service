package com.ashadkhan.wallet.alert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;

class DynamoDbProcessedEventsTest {

    private static final Instant NOW = Instant.parse("2026-11-19T10:00:00Z");

    private final DynamoDbClient dynamoDb = mock(DynamoDbClient.class);
    private final DynamoDbProcessedEvents processed =
            new DynamoDbProcessedEvents(dynamoDb, "wallet-alert-events", Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void containsIsAStronglyConsistentGetByEventId() {
        when(dynamoDb.getItem(any(GetItemRequest.class)))
                .thenReturn(GetItemResponse.builder().item(Map.of("eventId", AttributeValue.fromS("17"))).build())
                .thenReturn(GetItemResponse.builder().build());

        assertThat(processed.contains("17")).isTrue();
        assertThat(processed.contains("18")).isFalse();

        ArgumentCaptor<GetItemRequest> get = ArgumentCaptor.forClass(GetItemRequest.class);
        verify(dynamoDb, times(2)).getItem(get.capture());
        assertThat(get.getAllValues().get(0).tableName()).isEqualTo("wallet-alert-events");
        assertThat(get.getAllValues().get(0).key()).isEqualTo(Map.of("eventId", AttributeValue.fromS("17")));
        assertThat(get.getAllValues().get(0).consistentRead()).isTrue();
    }

    @Test
    void addRecordsTheIdUntilTtlRemovesItAfterFourteenDays() {
        processed.add("17");

        ArgumentCaptor<PutItemRequest> put = ArgumentCaptor.forClass(PutItemRequest.class);
        verify(dynamoDb).putItem(put.capture());
        assertThat(put.getValue().tableName()).isEqualTo("wallet-alert-events");
        assertThat(put.getValue().item()).isEqualTo(Map.of(
                "eventId", AttributeValue.fromS("17"),
                "expiresAt", AttributeValue.fromN(Long.toString(NOW.plus(Duration.ofDays(14)).getEpochSecond()))));
    }
}
