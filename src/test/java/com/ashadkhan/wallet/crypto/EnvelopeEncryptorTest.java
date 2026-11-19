package com.ashadkhan.wallet.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

class EnvelopeEncryptorTest {

    private static final String CARD = "{\"number\":\"4242424242424242\",\"expiryMonth\":12,\"expiryYear\":2030}";

    private final LocalDataKeyProvider keys = new LocalDataKeyProvider(randomKey(), "test-key-v1");
    private final EnvelopeEncryptor encryptor = new EnvelopeEncryptor(keys);

    @Test
    void roundTrips() {
        EncryptedValue encrypted = encryptor.encrypt(CARD, "customer:1");

        assertThat(encryptor.decrypt(encrypted, "customer:1")).isEqualTo(CARD);
        assertThat(encrypted.masterKeyId()).isEqualTo("test-key-v1");
    }

    @Test
    void ciphertextRevealsNothingAndEveryValueGetsItsOwnDataKey() {
        EncryptedValue first = encryptor.encrypt(CARD, "customer:1");
        EncryptedValue second = encryptor.encrypt(CARD, "customer:1");

        assertThat(new String(first.ciphertext(), StandardCharsets.ISO_8859_1)).doesNotContain("4242424242424242");
        assertThat(first.ciphertext()).isNotEqualTo(second.ciphertext());           // fresh IV and key
        assertThat(first.encryptedDataKey()).isNotEqualTo(second.encryptedDataKey()); // per-value data key
    }

    @Test
    void tamperedCiphertextIsDetected() {
        EncryptedValue encrypted = encryptor.encrypt(CARD, "customer:1");
        byte[] tampered = Arrays.copyOf(encrypted.ciphertext(), encrypted.ciphertext().length);
        tampered[20] ^= 1; // flip one bit

        assertThatThrownBy(() -> encryptor.decrypt(
                new EncryptedValue(tampered, encrypted.encryptedDataKey(), encrypted.masterKeyId()), "customer:1"))
                .isInstanceOf(CryptoException.class);
    }

    @Test
    void ciphertextIsBoundToItsContext() {
        EncryptedValue encrypted = encryptor.encrypt(CARD, "customer:1");

        // e.g. a ciphertext copied into another customer's row
        assertThatThrownBy(() -> encryptor.decrypt(encrypted, "customer:2")).isInstanceOf(CryptoException.class);
    }

    @Test
    void anotherMasterKeyCannotUnwrapTheDataKey() {
        EncryptedValue encrypted = encryptor.encrypt(CARD, "customer:1");
        EnvelopeEncryptor otherService = new EnvelopeEncryptor(new LocalDataKeyProvider(randomKey(), "test-key-v1"));

        assertThatThrownBy(() -> otherService.decrypt(encrypted, "customer:1")).isInstanceOf(CryptoException.class);
    }

    @Test
    void masterKeyMustBe256Bits() {
        assertThatThrownBy(() -> new LocalDataKeyProvider(new byte[16], "short"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static byte[] randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return key;
    }
}
