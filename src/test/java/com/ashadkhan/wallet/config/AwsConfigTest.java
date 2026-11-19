package com.ashadkhan.wallet.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import software.amazon.awssdk.awscore.AwsServiceClientConfiguration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.kms.KmsClient;
import software.amazon.awssdk.services.sns.SnsClient;

class AwsConfigTest {

    private static final URI LOCALSTACK = URI.create("http://localhost:4566");

    private final AwsConfig config = new AwsConfig();
    private final AwsProperties emulator =
            new AwsProperties("ap-south-1", LOCALSTACK, Duration.ofMillis(300), Duration.ofSeconds(1));

    @Test
    void everyClientGetsTheSameRegionEndpointAndTimeouts() {
        try (DynamoDbClient dynamoDb = config.dynamoDbClient(emulator);
             SnsClient sns = config.snsClient(emulator);
             KmsClient kms = config.kmsClient(emulator)) {
            assertConfigured(dynamoDb.serviceClientConfiguration());
            assertConfigured(sns.serviceClientConfiguration());
            assertConfigured(kms.serviceClientConfiguration());
        }
    }

    private static void assertConfigured(AwsServiceClientConfiguration client) {
        assertThat(client.region()).isEqualTo(Region.AP_SOUTH_1);
        assertThat(client.endpointOverride()).contains(LOCALSTACK);
        assertThat(client.overrideConfiguration().apiCallAttemptTimeout()).contains(Duration.ofMillis(300));
        assertThat(client.overrideConfiguration().apiCallTimeout()).contains(Duration.ofSeconds(1));
    }
}
