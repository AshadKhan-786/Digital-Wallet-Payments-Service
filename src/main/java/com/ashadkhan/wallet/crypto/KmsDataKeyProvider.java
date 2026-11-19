package com.ashadkhan.wallet.crypto;

import org.springframework.util.Assert;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.kms.KmsClient;
import software.amazon.awssdk.services.kms.model.DataKeySpec;
import software.amazon.awssdk.services.kms.model.DecryptRequest;
import software.amazon.awssdk.services.kms.model.DecryptResponse;
import software.amazon.awssdk.services.kms.model.GenerateDataKeyRequest;
import software.amazon.awssdk.services.kms.model.GenerateDataKeyResponse;

/**
 * Data keys from AWS KMS (wallet.crypto.provider=kms). The master key never leaves KMS; every use
 * of it is authorised by IAM and recorded in CloudTrail.
 * <ul>
 *   <li>{@link #generateDataKey()} = {@code GenerateDataKey(KeyId, KeySpec=AES_256)}: one call returns
 *       the new data key twice, in plaintext (encrypt with it, then discard it) and encrypted under
 *       the master key (store it next to the data);</li>
 *   <li>{@link #decryptDataKey} = {@code Decrypt(CiphertextBlob, KeyId)}. Passing the key id makes KMS
 *       refuse a blob encrypted under any other key. It is the key stored with the card, not the
 *       configured one, so cards saved under an earlier key still decrypt after the key is changed.</li>
 * </ul>
 * SDK errors become {@link CryptoException}, the port's own exception. By then the SDK has already
 * retried throttling and server errors.
 */
public class KmsDataKeyProvider implements DataKeyProvider {

    private final KmsClient kms;
    private final String keyId;

    /** @param keyId key ARN, key id or alias (e.g. {@code alias/wallet-card-vault}) */
    public KmsDataKeyProvider(KmsClient kms, String keyId) {
        Assert.hasText(keyId, "wallet.crypto.kms.key-id must be set when wallet.crypto.provider=kms");
        this.kms = kms;
        this.keyId = keyId;
    }

    @Override
    public DataKey generateDataKey() {
        GenerateDataKeyResponse response;
        try {
            response = kms.generateDataKey(GenerateDataKeyRequest.builder()
                    .keyId(keyId)
                    .keySpec(DataKeySpec.AES_256)
                    .build());
        } catch (SdkException e) {
            throw new CryptoException("KMS GenerateDataKey failed for key " + keyId, e);
        }
        // The response's key id is the key ARN even when an alias is configured. The ARN is what
        // each card records: an alias can later be pointed at a different key.
        return new DataKey(plaintext(response.plaintext()), response.ciphertextBlob().asByteArray(), response.keyId());
    }

    @Override
    public byte[] decryptDataKey(byte[] encryptedDataKey, String masterKeyId) {
        DecryptResponse response;
        try {
            response = kms.decrypt(DecryptRequest.builder()
                    .ciphertextBlob(SdkBytes.fromByteArray(encryptedDataKey))
                    .keyId(masterKeyId)
                    .build());
        } catch (SdkException e) {
            throw new CryptoException("KMS Decrypt failed for key " + masterKeyId, e);
        }
        return plaintext(response.plaintext());
    }

    /**
     * Returns the SDK's own array rather than a copy: EnvelopeEncryptor wipes the plaintext key
     * after use, and that wipe only helps if no second copy is left on the heap.
     */
    private static byte[] plaintext(SdkBytes key) {
        return key.asByteArrayUnsafe();
    }
}
