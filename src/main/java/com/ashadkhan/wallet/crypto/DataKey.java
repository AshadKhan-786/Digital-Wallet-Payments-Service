package com.ashadkhan.wallet.crypto;

/**
 * A data encryption key in two forms, as returned by KMS GenerateDataKey.
 *
 * @param plaintext   the raw AES-256 key: use it once, then discard it
 * @param encrypted   the same key encrypted under the master key: safe to store next to the data
 * @param masterKeyId which master key encrypted it (needed to decrypt it later)
 */
public record DataKey(byte[] plaintext, byte[] encrypted, String masterKeyId) {
}
