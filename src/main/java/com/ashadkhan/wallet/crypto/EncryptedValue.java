package com.ashadkhan.wallet.crypto;

/**
 * Everything needed to decrypt a value later, all of it safe to store in the database.
 *
 * @param ciphertext       iv || AES-256-GCM ciphertext || tag, under a per-value data key
 * @param encryptedDataKey that data key, encrypted under the master key
 * @param masterKeyId      which master key (KMS key) encrypted the data key
 */
public record EncryptedValue(byte[] ciphertext, byte[] encryptedDataKey, String masterKeyId) {
}
