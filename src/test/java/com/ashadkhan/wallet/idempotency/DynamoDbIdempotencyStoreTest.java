package com.ashadkhan.wallet.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.DeleteItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.ProvisionedThroughputExceededException;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;

/**
 * The DynamoDB store against a mocked client: the requests it sends (key, attribute types,
 * condition expressions) and how it maps DynamoDB's answers back to the IdempotencyStore contract.
 */
class DynamoDbIdempotencyStoreTest {

    private static final Instant NOW = Instant.parse("2026-11-19T10:00:00.123456Z");
    private static final String TABLE = "wallet-idempotency-keys";
    private static final String KEY = "transfer:42:6f1c2b7e";

    private final DynamoDbClient dynamoDb = mock(DynamoDbClient.class);
    private final DynamoDbIdempotencyStore store =
            new DynamoDbIdempotencyStore(dynamoDb, TABLE, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void tryCreateIsAPutThatSucceedsOnlyIfTheKeyIsAbsent() {
        assertThat(store.tryCreate(inProgress(NOW.plusSeconds(30)))).isTrue();

        PutItemRequest put = capturePut();
        assertThat(put.tableName()).isEqualTo(TABLE);
        assertThat(put.conditionExpression()).isEqualTo("attribute_not_exists(pk) OR expiresAt < :now");
        assertThat(put.expressionAttributeValues()).isEqualTo(Map.of(":now", n(NOW.getEpochSecond())));
        assertThat(put.item())
                .containsEntry("pk", s(KEY))
                .containsEntry("requestHash", s("hash-1"))
                .containsEntry("status", s("IN_PROGRESS"))
                .containsEntry("lockedUntil", n(NOW.plusSeconds(30).toEpochMilli()))
                .containsEntry("expiresAt", n(NOW.plus(24, ChronoUnit.HOURS).getEpochSecond())) // TTL: seconds
                .containsEntry("createdAt", n(NOW.toEpochMilli()))
                .doesNotContainKey("responseBody"); // DynamoDB has no null string: absent until completed
    }

    @Test
    void tryCreateLosesWhenTheConditionFails() {
        when(dynamoDb.putItem(any(PutItemRequest.class))).thenThrow(conditionFailed());

        assertThat(store.tryCreate(inProgress(NOW.plusSeconds(30)))).isFalse();
    }

    @Test
    void otherDynamoDbErrorsPropagateSoTheRequestFailsClosed() {
        when(dynamoDb.putItem(any(PutItemRequest.class)))
                .thenThrow(ProvisionedThroughputExceededException.builder().message("slow down").build());

        assertThatThrownBy(() -> store.tryCreate(inProgress(NOW.plusSeconds(30))))
                .isInstanceOf(ProvisionedThroughputExceededException.class);
    }

    @Test
    void findIsAStronglyConsistentReadOfWhatTryCreateWrote() {
        IdempotencyRecord created = inProgress(NOW.plusSeconds(30));
        store.tryCreate(created);
        Map<String, AttributeValue> written = capturePut().item();
        when(dynamoDb.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder().item(written).build());

        IdempotencyRecord found = store.find(KEY).orElseThrow();

        ArgumentCaptor<GetItemRequest> get = ArgumentCaptor.forClass(GetItemRequest.class);
        verify(dynamoDb).getItem(get.capture());
        assertThat(get.getValue().tableName()).isEqualTo(TABLE);
        assertThat(get.getValue().key()).isEqualTo(Map.of("pk", s(KEY)));
        assertThat(get.getValue().consistentRead()).isTrue();
        // Stored as epoch milliseconds (lease) and epoch seconds (TTL)
        assertThat(found).isEqualTo(new IdempotencyRecord(KEY, "hash-1", IdempotencyStatus.IN_PROGRESS, null,
                created.lockedUntil().truncatedTo(ChronoUnit.MILLIS),
                created.expiresAt().truncatedTo(ChronoUnit.SECONDS)));
    }

    @Test
    void findReadsACompletedResponse() {
        Map<String, AttributeValue> item = item(NOW.plusSeconds(3600));
        item.put("status", s("COMPLETED"));
        item.put("responseBody", s("{\"transferId\":7}"));
        when(dynamoDb.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder().item(item).build());

        IdempotencyRecord found = store.find(KEY).orElseThrow();

        assertThat(found.isCompleted()).isTrue();
        assertThat(found.responseBody()).isEqualTo("{\"transferId\":7}");
    }

    @Test
    void findReturnsEmptyWhenThereIsNoItem() {
        when(dynamoDb.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder().build());

        assertThat(store.find(KEY)).isEmpty();
    }

    @Test
    void anItemPastItsExpiryCountsAsAbsentEvenBeforeTtlDeletesIt() {
        when(dynamoDb.getItem(any(GetItemRequest.class)))
                .thenReturn(GetItemResponse.builder().item(item(NOW.minusSeconds(1))).build());

        assertThat(store.find(KEY)).isEmpty();
    }

    @Test
    void takeOverIsACompareAndSetOnTheLease() {
        Instant expected = NOW.minusSeconds(5);
        Instant renewed = NOW.plusSeconds(30);

        assertThat(store.tryTakeOver(KEY, expected, renewed)).isTrue();

        UpdateItemRequest update = captureUpdate();
        assertThat(update.tableName()).isEqualTo(TABLE);
        assertThat(update.key()).isEqualTo(Map.of("pk", s(KEY)));
        assertThat(update.updateExpression()).isEqualTo("SET lockedUntil = :newLease");
        assertThat(update.conditionExpression()).isEqualTo("#status = :inProgress AND lockedUntil = :expectedLease");
        assertThat(update.expressionAttributeNames()).isEqualTo(Map.of("#status", "status")); // reserved word
        assertThat(update.expressionAttributeValues()).isEqualTo(Map.of(
                ":newLease", n(renewed.toEpochMilli()),
                ":inProgress", s("IN_PROGRESS"),
                ":expectedLease", n(expected.toEpochMilli())));
    }

    @Test
    void takeOverLosesWhenAnotherRetryMovedTheLeaseFirst() {
        when(dynamoDb.updateItem(any(UpdateItemRequest.class))).thenThrow(conditionFailed());

        assertThat(store.tryTakeOver(KEY, NOW.minusSeconds(5), NOW.plusSeconds(30))).isFalse();
    }

    @Test
    void completeStoresTheResponseOnlyIfTheItemStillExists() {
        store.complete(KEY, "{\"transferId\":7}");

        UpdateItemRequest update = captureUpdate();
        assertThat(update.key()).isEqualTo(Map.of("pk", s(KEY)));
        assertThat(update.updateExpression()).isEqualTo("SET #status = :completed, responseBody = :body");
        // UpdateItem is an upsert: without the condition a vanished key would come back half-written
        assertThat(update.conditionExpression()).isEqualTo("attribute_exists(pk)");
        assertThat(update.expressionAttributeValues()).isEqualTo(Map.of(
                ":completed", s("COMPLETED"),
                ":body", s("{\"transferId\":7}")));
    }

    @Test
    void completingAVanishedKeyDoesNotFailARequestWhoseMoneyAlreadyMoved() {
        when(dynamoDb.updateItem(any(UpdateItemRequest.class))).thenThrow(conditionFailed());

        assertThatCode(() -> store.complete(KEY, "{}")).doesNotThrowAnyException();
    }

    @Test
    void deleteRemovesTheItem() {
        store.delete(KEY);

        ArgumentCaptor<DeleteItemRequest> delete = ArgumentCaptor.forClass(DeleteItemRequest.class);
        verify(dynamoDb).deleteItem(delete.capture());
        assertThat(delete.getValue().tableName()).isEqualTo(TABLE);
        assertThat(delete.getValue().key()).isEqualTo(Map.of("pk", s(KEY)));
    }

    @Test
    void tableNameIsRequired() {
        assertThatThrownBy(() -> new DynamoDbIdempotencyStore(dynamoDb, " ", Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("wallet.idempotency.dynamodb.table");
    }

    private PutItemRequest capturePut() {
        ArgumentCaptor<PutItemRequest> put = ArgumentCaptor.forClass(PutItemRequest.class);
        verify(dynamoDb).putItem(put.capture());
        return put.getValue();
    }

    private UpdateItemRequest captureUpdate() {
        ArgumentCaptor<UpdateItemRequest> update = ArgumentCaptor.forClass(UpdateItemRequest.class);
        verify(dynamoDb).updateItem(update.capture());
        return update.getValue();
    }

    private static IdempotencyRecord inProgress(Instant lockedUntil) {
        return IdempotencyRecord.inProgress(KEY, "hash-1", lockedUntil, NOW.plus(24, ChronoUnit.HOURS));
    }

    /** An IN_PROGRESS item as DynamoDB would return it. */
    private static Map<String, AttributeValue> item(Instant expiresAt) {
        Map<String, AttributeValue> item = new HashMap<>();
        item.put("pk", s(KEY));
        item.put("requestHash", s("hash-1"));
        item.put("status", s("IN_PROGRESS"));
        item.put("lockedUntil", n(NOW.plusSeconds(30).toEpochMilli()));
        item.put("expiresAt", n(expiresAt.getEpochSecond()));
        item.put("createdAt", n(NOW.toEpochMilli()));
        return item;
    }

    private static ConditionalCheckFailedException conditionFailed() {
        return ConditionalCheckFailedException.builder().message("The conditional request failed").build();
    }

    private static AttributeValue s(String value) {
        return AttributeValue.fromS(value);
    }

    private static AttributeValue n(long value) {
        return AttributeValue.fromN(Long.toString(value));
    }
}
