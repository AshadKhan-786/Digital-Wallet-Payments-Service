package com.ashadkhan.wallet.idempotency;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.DeleteItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;

/**
 * Idempotency store on a DynamoDB table (wallet.idempotency.store=dynamodb). One item per key:
 *
 * <pre>
 * attribute     type  meaning
 * pk            S     partition key: the idempotency key, e.g. transfer:42:6f1c...
 * requestHash   S     SHA-256 of the first request's body
 * status        S     IN_PROGRESS or COMPLETED
 * responseBody  S     the response to replay, once COMPLETED
 * lockedUntil   N     lease, epoch milliseconds
 * expiresAt     N     the table's TTL attribute, epoch seconds (TTL requires seconds)
 * createdAt     N     epoch milliseconds
 * </pre>
 *
 * Every method is a single request, and the ones that must be atomic carry a condition expression,
 * so the semantics are exactly those of the JPA store. Two DynamoDB details shape the code:
 * <ul>
 *   <li>TTL deletes expired items lazily (typically within a few days), so an item past
 *       {@code expiresAt} counts as absent: {@code tryCreate} may overwrite it and {@code find} hides it;</li>
 *   <li>{@code UpdateItem} creates the item if it does not exist, so updates are conditional on the
 *       item being there.</li>
 * </ul>
 * Any other DynamoDB error propagates: the request fails and no money moves without its key.
 */
@Component
@ConditionalOnProperty(name = "wallet.idempotency.store", havingValue = "dynamodb")
public class DynamoDbIdempotencyStore implements IdempotencyStore {

    private static final Logger log = LoggerFactory.getLogger(DynamoDbIdempotencyStore.class);

    static final String PK = "pk";
    static final String REQUEST_HASH = "requestHash";
    static final String STATUS = "status";
    static final String RESPONSE_BODY = "responseBody";
    static final String LOCKED_UNTIL = "lockedUntil";
    static final String EXPIRES_AT = "expiresAt";
    static final String CREATED_AT = "createdAt";

    /** "status" is a DynamoDB reserved word, so expressions refer to it through this placeholder. */
    private static final Map<String, String> STATUS_NAME = Map.of("#status", STATUS);

    private final DynamoDbClient dynamoDb;
    private final String table;
    private final Clock clock;

    public DynamoDbIdempotencyStore(DynamoDbClient dynamoDb,
                                    @Value("${wallet.idempotency.dynamodb.table:}") String table,
                                    Clock clock) {
        Assert.hasText(table, "wallet.idempotency.dynamodb.table must be set when wallet.idempotency.store=dynamodb");
        this.dynamoDb = dynamoDb;
        this.table = table;
        this.clock = clock;
    }

    @Override
    public boolean tryCreate(IdempotencyRecord record) {
        Map<String, AttributeValue> item = new HashMap<>();
        item.put(PK, s(record.key()));
        item.put(REQUEST_HASH, s(record.requestHash()));
        item.put(STATUS, s(record.status().name()));
        if (record.responseBody() != null) {
            item.put(RESPONSE_BODY, s(record.responseBody()));
        }
        item.put(LOCKED_UNTIL, n(record.lockedUntil().toEpochMilli()));
        item.put(EXPIRES_AT, n(record.expiresAt().getEpochSecond()));
        item.put(CREATED_AT, n(clock.millis()));
        try {
            dynamoDb.putItem(PutItemRequest.builder()
                    .tableName(table)
                    .item(item)
                    .conditionExpression("attribute_not_exists(pk) OR expiresAt < :now") // insert if absent
                    .expressionAttributeValues(Map.of(":now", n(clock.instant().getEpochSecond())))
                    .build());
            return true;
        } catch (ConditionalCheckFailedException e) {
            return false; // the key exists: another request is running it or has completed it
        }
    }

    @Override
    public Optional<IdempotencyRecord> find(String key) {
        GetItemResponse response = dynamoDb.getItem(GetItemRequest.builder()
                .tableName(table)
                .key(keyOf(key))
                .consistentRead(true) // must see a key another instance wrote a moment ago
                .build());
        if (!response.hasItem() || isExpired(response.item())) {
            return Optional.empty();
        }
        return Optional.of(toRecord(response.item()));
    }

    @Override
    public boolean tryTakeOver(String key, Instant expectedLockedUntil, Instant newLockedUntil) {
        try {
            dynamoDb.updateItem(UpdateItemRequest.builder()
                    .tableName(table)
                    .key(keyOf(key))
                    .updateExpression("SET lockedUntil = :newLease")
                    // compare-and-set: of several retries that saw the same expired lease, one wins
                    .conditionExpression("#status = :inProgress AND lockedUntil = :expectedLease")
                    .expressionAttributeNames(STATUS_NAME)
                    .expressionAttributeValues(Map.of(
                            ":newLease", n(newLockedUntil.toEpochMilli()),
                            ":inProgress", s(IdempotencyStatus.IN_PROGRESS.name()),
                            ":expectedLease", n(expectedLockedUntil.toEpochMilli())))
                    .build());
            return true;
        } catch (ConditionalCheckFailedException e) {
            return false;
        }
    }

    @Override
    public void complete(String key, String responseBody) {
        try {
            dynamoDb.updateItem(UpdateItemRequest.builder()
                    .tableName(table)
                    .key(keyOf(key))
                    .updateExpression("SET #status = :completed, responseBody = :body")
                    // without it, completing a key that was deleted would create an item with no hash and no TTL
                    .conditionExpression("attribute_exists(pk)")
                    .expressionAttributeNames(STATUS_NAME)
                    .expressionAttributeValues(Map.of(
                            ":completed", s(IdempotencyStatus.COMPLETED.name()),
                            ":body", s(responseBody)))
                    .build());
        } catch (ConditionalCheckFailedException e) {
            // Like the JPA store's UPDATE matching no row. The money has moved; a retry is still
            // safe because the ledger reference finds the posted transaction.
            log.warn("Idempotency key {} was gone before it could be completed", key);
        }
    }

    @Override
    public void delete(String key) {
        dynamoDb.deleteItem(DeleteItemRequest.builder().tableName(table).key(keyOf(key)).build());
    }

    private boolean isExpired(Map<String, AttributeValue> item) {
        return Long.parseLong(item.get(EXPIRES_AT).n()) < clock.instant().getEpochSecond();
    }

    private static IdempotencyRecord toRecord(Map<String, AttributeValue> item) {
        AttributeValue responseBody = item.get(RESPONSE_BODY);
        return new IdempotencyRecord(
                item.get(PK).s(),
                item.get(REQUEST_HASH).s(),
                IdempotencyStatus.valueOf(item.get(STATUS).s()),
                responseBody == null ? null : responseBody.s(),
                Instant.ofEpochMilli(Long.parseLong(item.get(LOCKED_UNTIL).n())),
                Instant.ofEpochSecond(Long.parseLong(item.get(EXPIRES_AT).n())));
    }

    private static Map<String, AttributeValue> keyOf(String key) {
        return Map.of(PK, s(key));
    }

    private static AttributeValue s(String value) {
        return AttributeValue.fromS(value);
    }

    private static AttributeValue n(long value) {
        return AttributeValue.fromN(Long.toString(value));
    }
}
