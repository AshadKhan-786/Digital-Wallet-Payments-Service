package com.ashadkhan.wallet.config;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings shared by the AWS SDK clients (DynamoDB, SNS, KMS). Credentials are never configured
 * here: the SDK's default chain finds them (the EC2 instance role in AWS).
 *
 * @param region                e.g. {@code ap-south-1}; unset = the SDK's default chain
 *                              ({@code AWS_REGION}, then instance metadata)
 * @param endpoint              unset in AWS; points every client at an emulator such as LocalStack
 * @param apiCallAttemptTimeout limit for one HTTP attempt
 * @param apiCallTimeout        limit for a whole call, the SDK's retries included
 */
@ConfigurationProperties(prefix = "wallet.aws")
public record AwsProperties(String region,
                            URI endpoint,
                            @DefaultValue("500ms") Duration apiCallAttemptTimeout,
                            @DefaultValue("2s") Duration apiCallTimeout) {
}
