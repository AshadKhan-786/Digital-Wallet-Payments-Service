package com.ashadkhan.wallet.crypto;

import java.util.Base64;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.services.kms.KmsClient;

@Configuration
public class CryptoConfig {

    /** wallet.crypto.provider=local (default): a development master key from configuration. */
    @Bean
    @ConditionalOnProperty(name = "wallet.crypto.provider", havingValue = "local", matchIfMissing = true)
    public DataKeyProvider localDataKeyProvider(@Value("${wallet.crypto.local-master-key}") String base64Key,
                                                @Value("${wallet.crypto.local-master-key-id}") String keyId) {
        return new LocalDataKeyProvider(Base64.getDecoder().decode(base64Key), keyId);
    }

    /** wallet.crypto.provider=kms: the master key stays in AWS KMS (KmsClient from AwsConfig). */
    @Bean
    @ConditionalOnProperty(name = "wallet.crypto.provider", havingValue = "kms")
    public DataKeyProvider kmsDataKeyProvider(KmsClient kms, @Value("${wallet.crypto.kms.key-id:}") String keyId) {
        return new KmsDataKeyProvider(kms, keyId);
    }
}
