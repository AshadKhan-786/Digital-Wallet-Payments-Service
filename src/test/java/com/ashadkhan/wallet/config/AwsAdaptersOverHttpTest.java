package com.ashadkhan.wallet.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import com.ashadkhan.wallet.crypto.CryptoException;
import com.ashadkhan.wallet.crypto.DataKey;
import com.ashadkhan.wallet.crypto.KmsDataKeyProvider;
import com.ashadkhan.wallet.idempotency.DynamoDbIdempotencyStore;
import com.ashadkhan.wallet.idempotency.IdempotencyRecord;
import com.ashadkhan.wallet.outbox.OutboxEvent;
import com.ashadkhan.wallet.outbox.SnsEventPublisher;
import com.ashadkhan.wallet.support.StubAwsEndpoint;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.kms.KmsClient;
import software.amazon.awssdk.services.kms.model.InvalidCiphertextException;
import software.amazon.awssdk.services.sns.SnsClient;

/**
 * The three adapters through the real AWS SDK (serialisation, SigV4 signing, the Apache HTTP
 * client, error unmarshalling) against a local stub endpoint instead of AWS. The mocked-client tests
 * check what each adapter asks for; these check that the SDK on this classpath really sends it in the
 * service's wire format and turns the service's error responses into the exceptions the adapters catch.
 */
class AwsAdaptersOverHttpTest {

    private static final AwsCredentialsProvider TEST_CREDENTIALS =
            StaticCredentialsProvider.create(AwsBasicCredentials.create("test-access-key", "test-secret-key"));
    private static final String DYNAMODB_JSON = "application/x-amz-json-1.0";
    private static final String KMS_JSON = "application/x-amz-json-1.1";
    private static final String TOPIC = "arn:aws:sns:ap-south-1:111122223333:wallet-events";
    private static final String KEY_ARN = "arn:aws:kms:ap-south-1:111122223333:key/1234abcd-12ab-34cd-56ef-1234567890ab";
    private static final Instant NOW = Instant.parse("2026-11-19T10:00:00Z");
    private static final ObjectMapper JSON = new ObjectMapper();

    private static StubAwsEndpoint aws;
    private static AwsProperties settings;

    @BeforeAll
    static void startStub() throws IOException {
        aws = new StubAwsEndpoint();
        settings = new AwsProperties("ap-south-1", aws.uri(), Duration.ofSeconds(2), Duration.ofSeconds(5));
    }

    @AfterAll
    static void stopStub() {
        aws.close();
    }

    @Test
    void dynamoDbStoreSendsAConditionalPutAndRecognisesAFailedCondition() throws IOException {
        try (DynamoDbClient client = AwsConfig.configure(DynamoDbClient.builder(), settings)
                .credentialsProvider(TEST_CREDENTIALS).build()) {
            DynamoDbIdempotencyStore store = idempotencyStore(client);
            IdempotencyRecord record = IdempotencyRecord.inProgress("transfer:42:k1", "hash-1",
                    NOW.plusSeconds(30), NOW.plus(Duration.ofHours(24)));

            aws.respond(200, DYNAMODB_JSON, "{}");
            assertThat(store.tryCreate(record)).isTrue();

            StubAwsEndpoint.Request put = aws.lastRequest();
            assertThat(put.target()).isEqualTo("DynamoDB_20120810.PutItem");
            JsonNode body = JSON.readTree(put.body());
            assertThat(body.path("TableName").asText()).isEqualTo("wallet-idempotency-keys");
            assertThat(body.path("ConditionExpression").asText()).isEqualTo("attribute_not_exists(pk) OR expiresAt < :now");
            assertThat(body.at("/Item/pk/S").asText()).isEqualTo("transfer:42:k1");
            assertThat(body.at("/Item/expiresAt/N").asText())
                    .isEqualTo(String.valueOf(NOW.plus(Duration.ofHours(24)).getEpochSecond()));

            aws.respond(400, DYNAMODB_JSON, """
                    {"__type":"com.amazonaws.dynamodb.v20120810#ConditionalCheckFailedException",\
                    "message":"The conditional request failed"}""");
            assertThat(store.tryCreate(record)).as("the key exists").isFalse();
        }
    }

    @Test
    void dynamoDbStoreReadsWithAStronglyConsistentGet() throws IOException {
        try (DynamoDbClient client = AwsConfig.configure(DynamoDbClient.builder(), settings)
                .credentialsProvider(TEST_CREDENTIALS).build()) {
            aws.respond(200, DYNAMODB_JSON, """
                    {"Item":{"pk":{"S":"transfer:42:k2"},"requestHash":{"S":"hash-2"},"status":{"S":"COMPLETED"},\
                    "responseBody":{"S":"{\\"transferId\\":7}"},"lockedUntil":{"N":"%d"},"expiresAt":{"N":"%d"}}}"""
                    .formatted(NOW.toEpochMilli(), NOW.plus(Duration.ofHours(24)).getEpochSecond()));

            IdempotencyRecord found = idempotencyStore(client).find("transfer:42:k2").orElseThrow();

            assertThat(aws.lastRequest().target()).isEqualTo("DynamoDB_20120810.GetItem");
            assertThat(JSON.readTree(aws.lastRequest().body()).path("ConsistentRead").asBoolean()).isTrue();
            assertThat(found.isCompleted()).isTrue();
            assertThat(found.responseBody()).isEqualTo("{\"transferId\":7}");
        }
    }

    @Test
    void snsPublisherSendsThePayloadWithItsMessageAttributes() {
        try (SnsClient client = AwsConfig.configure(SnsClient.builder(), settings)
                .credentialsProvider(TEST_CREDENTIALS).build()) {
            OutboxEvent event = mock(OutboxEvent.class);
            when(event.getId()).thenReturn(42L);
            when(event.getEventType()).thenReturn("TRANSFER_COMPLETED");
            when(event.getAggregateType()).thenReturn("transfer");
            when(event.getPayload()).thenReturn("{\"transferId\":1234,\"amount\":120.50}");
            aws.respond(200, "text/xml", """
                    <PublishResponse xmlns="http://sns.amazonaws.com/doc/2010-03-31/">
                      <PublishResult><MessageId>94f20ce6-13c5-43a0-9a9e-ca52d816e90b</MessageId></PublishResult>
                      <ResponseMetadata><RequestId>f187a3c1-376f-11df-8963-01868b7c937a</RequestId></ResponseMetadata>
                    </PublishResponse>""");

            new SnsEventPublisher(client, TOPIC).publish(event);

            // SNS speaks the AWS Query protocol: a form-encoded body
            Map<String, String> form = formParameters(aws.lastRequest().body());
            assertThat(form)
                    .containsEntry("Action", "Publish")
                    .containsEntry("TopicArn", TOPIC)
                    .containsEntry("Message", "{\"transferId\":1234,\"amount\":120.50}");
            assertThat(messageAttributes(form)).isEqualTo(Map.of(
                    "eventType", "TRANSFER_COMPLETED", "aggregateType", "transfer", "eventId", "42"));
        }
    }

    @Test
    void kmsProviderGetsADataKeyAndReportsABadCiphertext() throws IOException {
        try (KmsClient client = AwsConfig.configure(KmsClient.builder(), settings)
                .credentialsProvider(TEST_CREDENTIALS).build()) {
            KmsDataKeyProvider provider = new KmsDataKeyProvider(client, "alias/wallet-card-vault");
            byte[] plaintext = "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.US_ASCII);
            byte[] wrapped = "wrapped-data-key-blob".getBytes(StandardCharsets.US_ASCII);
            aws.respond(200, KMS_JSON, """
                    {"CiphertextBlob":"%s","KeyId":"%s","Plaintext":"%s"}"""
                    .formatted(base64(wrapped), KEY_ARN, base64(plaintext)));

            DataKey dataKey = provider.generateDataKey();

            assertThat(aws.lastRequest().target()).isEqualTo("TrentService.GenerateDataKey");
            JsonNode request = JSON.readTree(aws.lastRequest().body());
            assertThat(request.path("KeyId").asText()).isEqualTo("alias/wallet-card-vault");
            assertThat(request.path("KeySpec").asText()).isEqualTo("AES_256");
            assertThat(dataKey.plaintext()).isEqualTo(plaintext);
            assertThat(dataKey.encrypted()).isEqualTo(wrapped);
            assertThat(dataKey.masterKeyId()).isEqualTo(KEY_ARN);

            aws.respond(400, KMS_JSON, "{\"__type\":\"InvalidCiphertextException\",\"message\":\"\"}");
            assertThatThrownBy(() -> provider.decryptDataKey(wrapped, KEY_ARN))
                    .isInstanceOf(CryptoException.class)
                    .hasCauseInstanceOf(InvalidCiphertextException.class);
            assertThat(aws.lastRequest().target()).isEqualTo("TrentService.Decrypt");
        }
    }

    private static DynamoDbIdempotencyStore idempotencyStore(DynamoDbClient client) {
        return new DynamoDbIdempotencyStore(client, "wallet-idempotency-keys", Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static Map<String, String> formParameters(String body) {
        Map<String, String> parameters = new HashMap<>();
        for (String pair : body.split("&")) {
            int equals = pair.indexOf('=');
            parameters.put(URLDecoder.decode(pair.substring(0, equals), StandardCharsets.UTF_8),
                    URLDecoder.decode(pair.substring(equals + 1), StandardCharsets.UTF_8));
        }
        return parameters;
    }

    /** MessageAttributes.entry.N.Name / .Value.DataType / .Value.StringValue, as a name -> value map. */
    private static Map<String, String> messageAttributes(Map<String, String> form) {
        Map<String, String> attributes = new HashMap<>();
        for (int i = 1; form.containsKey("MessageAttributes.entry." + i + ".Name"); i++) {
            String entry = "MessageAttributes.entry." + i;
            assertThat(form.get(entry + ".Value.DataType")).isEqualTo("String");
            attributes.put(form.get(entry + ".Name"), form.get(entry + ".Value.StringValue"));
        }
        return attributes;
    }

    private static String base64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }
}
