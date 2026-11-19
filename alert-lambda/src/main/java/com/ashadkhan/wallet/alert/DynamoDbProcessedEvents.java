package com.ashadkhan.wallet.alert;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;

import software.amazon.awssdk.auth.credentials.EnvironmentVariableCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;

/**
 * Handled event ids in a DynamoDB table: partition key {@code eventId} (S) and TTL attribute
 * {@code expiresAt} (N, epoch seconds). An id is kept for 14 days, as long as SQS can keep a
 * message, so no redelivery outlives its record; TTL then deletes it at no cost.
 */
final class DynamoDbProcessedEvents implements ProcessedEvents {

    static final Duration RETENTION = Duration.ofDays(14);

    private final DynamoDbClient dynamoDb;
    private final String table;
    private final Clock clock;

    DynamoDbProcessedEvents(DynamoDbClient dynamoDb, String table, Clock clock) {
        this.dynamoDb = dynamoDb;
        this.table = table;
        this.clock = clock;
    }

    /**
     * For the Lambda runtime. Region and credentials are read straight from the environment variables
     * Lambda sets, skipping the SDK's discovery chains, which cost cold-start time.
     */
    static DynamoDbProcessedEvents fromEnvironment(Map<String, String> env) {
        String table = required(env, "PROCESSED_EVENTS_TABLE");
        DynamoDbClient client = DynamoDbClient.builder()
                .region(Region.of(required(env, "AWS_REGION")))
                .credentialsProvider(EnvironmentVariableCredentialsProvider.create())
                .httpClient(UrlConnectionHttpClient.create())
                .build();
        return new DynamoDbProcessedEvents(client, table, Clock.systemUTC());
    }

    private static String required(Map<String, String> env, String name) {
        String value = env.get(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Environment variable " + name + " must be set");
        }
        return value;
    }

    @Override
    public boolean contains(String eventId) {
        return dynamoDb.getItem(GetItemRequest.builder()
                .tableName(table)
                .key(Map.of("eventId", AttributeValue.fromS(eventId)))
                .consistentRead(true) // see an id recorded a moment ago by another invocation
                .build())
                .hasItem();
    }

    @Override
    public void add(String eventId) {
        long expiresAt = clock.instant().plus(RETENTION).getEpochSecond();
        dynamoDb.putItem(PutItemRequest.builder()
                .tableName(table)
                .item(Map.of(
                        "eventId", AttributeValue.fromS(eventId),
                        "expiresAt", AttributeValue.fromN(Long.toString(expiresAt))))
                .build());
    }
}
