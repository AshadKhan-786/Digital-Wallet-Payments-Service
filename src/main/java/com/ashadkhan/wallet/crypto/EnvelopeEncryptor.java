package com.ashadkhan.wallet.crypto;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

/**
 * Envelope encryption: each value is encrypted locally with its own random data key (AES-256-GCM),
 * and only that small data key is encrypted by the master key (KMS). Benefits:
 * <ul>
 *   <li>one KMS call per value instead of sending the data to KMS (KMS Encrypt is limited to 4 KB);</li>
 *   <li>the master key never leaves KMS; rotating it only re-wraps data keys, not the data;</li>
 *   <li>a leaked database dump is useless without permission to call KMS Decrypt.</li>
 * </ul>
 * The {@code context} (KMS calls it "encryption context") is bound to the ciphertext as AAD: a
 * value copied to another customer's row cannot be decrypted there.
 */
@Component
public class EnvelopeEncryptor {

    private final DataKeyProvider keys;

    public EnvelopeEncryptor(DataKeyProvider keys) {
        this.keys = keys;
    }

    public EncryptedValue encrypt(String plaintext, String context) {
        DataKey dataKey = keys.generateDataKey();
        try {
            byte[] ciphertext = AesGcm.encrypt(new SecretKeySpec(dataKey.plaintext(), "AES"),
                    plaintext.getBytes(StandardCharsets.UTF_8), context.getBytes(StandardCharsets.UTF_8));
            return new EncryptedValue(ciphertext, dataKey.encrypted(), dataKey.masterKeyId());
        } finally {
            Arrays.fill(dataKey.plaintext(), (byte) 0); // best effort: do not keep the raw key around
        }
    }

    public String decrypt(EncryptedValue value, String context) {
        byte[] dataKey = keys.decryptDataKey(value.encryptedDataKey(), value.masterKeyId());
        try {
            byte[] plaintext = AesGcm.decrypt(new SecretKeySpec(dataKey, "AES"), value.ciphertext(),
                    context.getBytes(StandardCharsets.UTF_8));
            return new String(plaintext, StandardCharsets.UTF_8);
        } finally {
            Arrays.fill(dataKey, (byte) 0);
        }
    }
}
