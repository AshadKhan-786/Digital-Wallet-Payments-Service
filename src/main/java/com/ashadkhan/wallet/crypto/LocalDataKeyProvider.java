package com.ashadkhan.wallet.crypto;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/**
 * Development/test stand-in for KMS: data keys are wrapped with a 256-bit master key held in memory.
 * In production the master key must never be in the application's memory or configuration; that is
 * exactly what the KMS adapter fixes.
 */
public class LocalDataKeyProvider implements DataKeyProvider {

    private static final int KEY_BYTES = 32;

    private final SecretKey masterKey;
    private final String masterKeyId;
    private final SecureRandom random = new SecureRandom();

    public LocalDataKeyProvider(byte[] masterKey, String masterKeyId) {
        if (masterKey.length != KEY_BYTES) {
            throw new IllegalArgumentException("Master key must be 256 bits (32 bytes), got " + masterKey.length);
        }
        this.masterKey = new SecretKeySpec(masterKey, "AES");
        this.masterKeyId = masterKeyId;
    }

    @Override
    public DataKey generateDataKey() {
        byte[] dataKey = new byte[KEY_BYTES];
        random.nextBytes(dataKey);
        byte[] encrypted = AesGcm.encrypt(masterKey, dataKey, masterKeyId.getBytes(StandardCharsets.UTF_8));
        return new DataKey(dataKey, encrypted, masterKeyId);
    }

    @Override
    public byte[] decryptDataKey(byte[] encryptedDataKey, String keyId) {
        if (!masterKeyId.equals(keyId)) {
            throw new CryptoException("Unknown master key " + keyId, null);
        }
        return AesGcm.decrypt(masterKey, encryptedDataKey, keyId.getBytes(StandardCharsets.UTF_8));
    }
}
