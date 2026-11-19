package com.ashadkhan.wallet.crypto;

/**
 * The two key-management operations envelope encryption needs, shaped like AWS KMS:
 * <ul>
 *   <li>{@link #generateDataKey()} = KMS {@code GenerateDataKey(KeyId, KeySpec=AES_256)}</li>
 *   <li>{@link #decryptDataKey(byte[], String)} = KMS {@code Decrypt(CiphertextBlob)}</li>
 * </ul>
 * {@link LocalDataKeyProvider} implements them with a master key from configuration (development and
 * tests). {@link KmsDataKeyProvider} calls the real API, so the master key never leaves KMS and every
 * use of it is authorised by IAM and logged in CloudTrail.
 */
public interface DataKeyProvider {

    DataKey generateDataKey();

    byte[] decryptDataKey(byte[] encryptedDataKey, String masterKeyId);
}
