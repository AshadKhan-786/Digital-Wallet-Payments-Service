package com.ashadkhan.wallet.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import com.ashadkhan.wallet.crypto.DataKeyProvider;
import com.ashadkhan.wallet.crypto.KmsDataKeyProvider;
import com.ashadkhan.wallet.idempotency.DynamoDbIdempotencyStore;
import com.ashadkhan.wallet.idempotency.IdempotencyStore;
import com.ashadkhan.wallet.idempotency.JpaIdempotencyStore;
import com.ashadkhan.wallet.outbox.EventPublisher;
import com.ashadkhan.wallet.outbox.SnsEventPublisher;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

/**
 * The whole application starts with the 'aws' profile and wires the AWS adapters. Nothing calls
 * AWS: building an SDK client makes no network call, and credentials are only looked up on first use.
 */
@SpringBootTest(properties = {
        "wallet.aws.region=ap-south-1",
        "wallet.events.sns.topic-arn=arn:aws:sns:ap-south-1:111122223333:wallet-events",
        "wallet.crypto.kms.key-id=alias/wallet-card-vault"})
@ActiveProfiles({"test", "aws"})
class AwsProfileTest {

    @Autowired
    private ApplicationContext context;
    @Autowired
    private DynamoDbClient dynamoDb;

    @Test
    void everyAdapterSwitchesToItsAwsImplementation() {
        assertThat(context.getBean(IdempotencyStore.class)).isInstanceOf(DynamoDbIdempotencyStore.class);
        assertThat(context.getBeanNamesForType(JpaIdempotencyStore.class)).isEmpty();
        assertThat(context.getBean(EventPublisher.class)).isInstanceOf(SnsEventPublisher.class);
        assertThat(context.getBean(DataKeyProvider.class)).isInstanceOf(KmsDataKeyProvider.class);
    }

    @Test
    void clientsGetTheConfiguredRegionAndTimeouts() {
        var config = dynamoDb.serviceClientConfiguration();
        assertThat(config.region()).isEqualTo(Region.AP_SOUTH_1);
        assertThat(config.overrideConfiguration().apiCallAttemptTimeout()).contains(Duration.ofMillis(500));
        assertThat(config.overrideConfiguration().apiCallTimeout()).contains(Duration.ofSeconds(2));
        assertThat(config.endpointOverride()).isEmpty(); // the real AWS endpoint
    }
}
