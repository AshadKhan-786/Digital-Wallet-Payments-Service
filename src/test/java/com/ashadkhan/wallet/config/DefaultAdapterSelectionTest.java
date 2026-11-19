package com.ashadkhan.wallet.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.ashadkhan.wallet.crypto.DataKeyProvider;
import com.ashadkhan.wallet.crypto.LocalDataKeyProvider;
import com.ashadkhan.wallet.idempotency.IdempotencyStore;
import com.ashadkhan.wallet.idempotency.JpaIdempotencyStore;
import com.ashadkhan.wallet.outbox.EventPublisher;
import com.ashadkhan.wallet.outbox.LoggingEventPublisher;
import com.ashadkhan.wallet.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.kms.KmsClient;
import software.amazon.awssdk.services.sns.SnsClient;

/** Without any switch the service runs exactly as before the AWS adapters existed. */
class DefaultAdapterSelectionTest extends IntegrationTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void localImplementationsAreTheDefaultAndNoAwsClientIsCreated() {
        assertThat(context.getBean(IdempotencyStore.class)).isInstanceOf(JpaIdempotencyStore.class);
        assertThat(context.getBean(EventPublisher.class)).isInstanceOf(LoggingEventPublisher.class);
        assertThat(context.getBean(DataKeyProvider.class)).isInstanceOf(LocalDataKeyProvider.class);
        assertThat(context.getBeanNamesForType(DynamoDbClient.class)).isEmpty();
        assertThat(context.getBeanNamesForType(SnsClient.class)).isEmpty();
        assertThat(context.getBeanNamesForType(KmsClient.class)).isEmpty();
    }
}
