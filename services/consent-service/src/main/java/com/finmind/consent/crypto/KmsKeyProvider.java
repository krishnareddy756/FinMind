package com.finmind.consent.crypto;

import java.util.Map;

/**
 * Provider-neutral Key Management Service (KMS) abstraction confined strictly to consent-service (A-SEC-09).
 * Implementations (local dev KEK provider and AWS KMS production provider) wrap/unwrap per-record AES-256 DEKs
 * without exposing the KEK to application persistence.
 */
public interface KmsKeyProvider {

    GeneratedDataKey generateDataKey(Map<String, String> encryptionContext);

    byte[] decryptDataKey(String kmsKeyId, byte[] encryptedDek, Map<String, String> encryptionContext);

    String activeKeyId();

    record GeneratedDataKey(String kmsKeyId, byte[] plaintextDek, byte[] encryptedDek) {}
}
