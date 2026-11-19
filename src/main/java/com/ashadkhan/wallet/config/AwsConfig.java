package com.ashadkhan.wallet.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.awscore.client.builder.AwsClientBuilder;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.kms.KmsClient;
import software.amazon.awssdk.services.sns.SnsClient;

/**
 * AWS SDK clients, each created only when the adapter that uses it is switched on. With the
 * default settings none of them exists, so the service runs with no AWS account at all.
 * Spring closes them on shutdown (they are AutoCloseable).
 */
@Configuration
public class AwsConfig {

    @Bean
    @ConditionalOnProperty(name = "wallet.idempotency.store", havingValue = "dynamodb")
    public DynamoDbClient dynamoDbClient(AwsProperties aws) {
        return configure(DynamoDbClient.builder(), aws).build();
    }

    @Bean
    @ConditionalOnProperty(name = "wallet.events.publisher", havingValue = "sns")
    public SnsClient snsClient(AwsProperties aws) {
        return configure(SnsClient.builder(), aws).build();
    }

    @Bean
    @ConditionalOnProperty(name = "wallet.crypto.provider", havingValue = "kms")
    public KmsClient kmsClient(AwsProperties aws) {
        return configure(KmsClient.builder(), aws).build();
    }

    /**
     * Same region, endpoint and timeouts for every client. The timeouts matter on the request path:
     * without them a stalled AWS call would hold a request thread for the HTTP client's 30 s
     * socket timeout instead of failing fast.
     */
    static <B extends AwsClientBuilder<B, ?>> B configure(B builder, AwsProperties aws) {
        if (StringUtils.hasText(aws.region())) {
            builder.region(Region.of(aws.region()));
        }
        if (aws.endpoint() != null) {
            builder.endpointOverride(aws.endpoint());
        }
        return builder.overrideConfiguration(config -> config
                .apiCallAttemptTimeout(aws.apiCallAttemptTimeout())
                .apiCallTimeout(aws.apiCallTimeout()));
    }
}
