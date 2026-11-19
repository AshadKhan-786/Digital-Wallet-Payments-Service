package com.ashadkhan.wallet.crypto;

import java.util.Base64;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CryptoConfig {

    /** wallet.crypto.provider=local (default). A "kms" provider is the planned production adapter. */
    @Bean
    @ConditionalOnProperty(name = "wallet.crypto.provider", havingValue = "local", matchIfMissing = true)
    public DataKeyProvider localDataKeyProvider(@Value("${wallet.crypto.local-master-key}") String base64Key,
                                                @Value("${wallet.crypto.local-master-key-id}") String keyId) {
        return new LocalDataKeyProvider(Base64.getDecoder().decode(base64Key), keyId);
    }
}
