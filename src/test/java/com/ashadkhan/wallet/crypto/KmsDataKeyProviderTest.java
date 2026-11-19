package com.ashadkhan.wallet.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.security.SecureRandom;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.kms.KmsClient;
import software.amazon.awssdk.services.kms.model.DataKeySpec;
import software.amazon.awssdk.services.kms.model.DecryptRequest;
import software.amazon.awssdk.services.kms.model.DecryptResponse;
import software.amazon.awssdk.services.kms.model.GenerateDataKeyRequest;
import software.amazon.awssdk.services.kms.model.GenerateDataKeyResponse;
import software.amazon.awssdk.services.kms.model.InvalidCiphertextException;

class KmsDataKeyProviderTest {

    private static final String ALIAS = "alias/wallet-card-vault";
    private static final String KEY_ARN = "arn:aws:kms:ap-south-1:111122223333:key/1234abcd-12ab-34cd-56ef-1234567890ab";

    private final KmsClient kms = mock(KmsClient.class);
    private final KmsDataKeyProvider provider = new KmsDataKeyProvider(kms, ALIAS);

    @Test
    void generatesAnAes256DataKeyUnderTheConfiguredKey() {
        byte[] plaintext = bytes(32);
        byte[] wrapped = bytes(184);
        GenerateDataKeyResponse response = GenerateDataKeyResponse.builder()
                .plaintext(SdkBytes.fromByteArray(plaintext))
                .ciphertextBlob(SdkBytes.fromByteArray(wrapped))
                .keyId(KEY_ARN)
                .build();
        when(kms.generateDataKey(any(GenerateDataKeyRequest.class))).thenReturn(response);

        DataKey dataKey = provider.generateDataKey();

        ArgumentCaptor<GenerateDataKeyRequest> request = ArgumentCaptor.forClass(GenerateDataKeyRequest.class);
        verify(kms).generateDataKey(request.capture());
        assertThat(request.getValue().keyId()).isEqualTo(ALIAS);
        assertThat(request.getValue().keySpec()).isEqualTo(DataKeySpec.AES_256);
        assertThat(dataKey.plaintext()).isEqualTo(plaintext);
        assertThat(dataKey.encrypted()).isEqualTo(wrapped);
        assertThat(dataKey.masterKeyId()).as("the ARN is stored, not the alias").isEqualTo(KEY_ARN);
        assertThat(dataKey.plaintext()).as("no extra copy of the key that the encryptor's wipe would miss")
                .isSameAs(response.plaintext().asByteArrayUnsafe());
    }

    @Test
    void decryptsWithTheKeyRecordedNextToTheData() {
        byte[] wrapped = bytes(184);
        byte[] plaintext = bytes(32);
        when(kms.decrypt(any(DecryptRequest.class)))
                .thenReturn(DecryptResponse.builder().plaintext(SdkBytes.fromByteArray(plaintext)).keyId(KEY_ARN).build());

        assertThat(provider.decryptDataKey(wrapped, KEY_ARN)).isEqualTo(plaintext);

        ArgumentCaptor<DecryptRequest> request = ArgumentCaptor.forClass(DecryptRequest.class);
        verify(kms).decrypt(request.capture());
        assertThat(request.getValue().ciphertextBlob().asByteArray()).isEqualTo(wrapped);
        assertThat(request.getValue().keyId()).isEqualTo(KEY_ARN);
    }

    @Test
    void kmsErrorsBecomeCryptoExceptions() {
        InvalidCiphertextException tampered = InvalidCiphertextException.builder().message("invalid ciphertext").build();
        when(kms.decrypt(any(DecryptRequest.class))).thenThrow(tampered);
        SdkClientException unreachable = SdkClientException.create("Unable to execute HTTP request");
        when(kms.generateDataKey(any(GenerateDataKeyRequest.class))).thenThrow(unreachable);

        assertThatThrownBy(() -> provider.decryptDataKey(bytes(184), KEY_ARN))
                .isInstanceOf(CryptoException.class).hasCause(tampered);
        assertThatThrownBy(provider::generateDataKey)
                .isInstanceOf(CryptoException.class).hasCause(unreachable);
    }

    @Test
    void keyIdIsRequired() {
        assertThatThrownBy(() -> new KmsDataKeyProvider(kms, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("wallet.crypto.kms.key-id");
    }

    @Test
    void envelopeEncryptionRoundTripsThroughIt() {
        // A stand-in for the KMS service: wraps and unwraps data keys with a local master key.
        LocalDataKeyProvider kmsService = new LocalDataKeyProvider(bytes(32), "kms-master");
        when(kms.generateDataKey(any(GenerateDataKeyRequest.class))).thenAnswer(call -> {
            DataKey key = kmsService.generateDataKey(); // a fresh response per call, as from the real API
            return GenerateDataKeyResponse.builder()
                    .plaintext(SdkBytes.fromByteArray(key.plaintext()))
                    .ciphertextBlob(SdkBytes.fromByteArray(key.encrypted()))
                    .keyId(KEY_ARN)
                    .build();
        });
        when(kms.decrypt(any(DecryptRequest.class))).thenAnswer(call -> {
            DecryptRequest request = call.getArgument(0);
            byte[] key = kmsService.decryptDataKey(request.ciphertextBlob().asByteArray(), "kms-master");
            return DecryptResponse.builder().plaintext(SdkBytes.fromByteArray(key)).keyId(KEY_ARN).build();
        });
        EnvelopeEncryptor encryptor = new EnvelopeEncryptor(provider);

        EncryptedValue encrypted = encryptor.encrypt("{\"number\":\"4242424242424242\"}", "saved-card:customer:42");

        assertThat(encrypted.masterKeyId()).isEqualTo(KEY_ARN);
        assertThat(encryptor.decrypt(encrypted, "saved-card:customer:42")).isEqualTo("{\"number\":\"4242424242424242\"}");
    }

    private static byte[] bytes(int length) {
        byte[] bytes = new byte[length];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }
}
