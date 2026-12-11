package com.finmind.consent.crypto;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * AES-256-GCM envelope encryption primitive confined strictly to consent-service (A-SEC-09, AC-15).
 * Generates a unique 96-bit CSPRNG nonce per encryption operation, authenticates AAD binding ciphertext
 * to (userId, resourceId, provider), wraps per-record DEKs through KmsKeyProvider, and zeroizes plaintext DEKs.
 */
@Component
public final class EnvelopeCipher {

    public static final String ALGORITHM = "AES/GCM/NoPadding";
    public static final int DEK_LENGTH_BYTES = 32;
    public static final int GCM_NONCE_LENGTH_BYTES = 12;
    public static final int GCM_TAG_LENGTH_BITS = 128;

    private final SecureRandom secureRandom = new SecureRandom();

    public EncryptedPayload encrypt(
            String plaintext, String aad, Map<String, String> kmsContext, KmsKeyProvider kmsKeyProvider) {
        if (plaintext == null || plaintext.isEmpty()) {
            throw new EnvelopeCryptoException("Plaintext secret must not be null or empty.");
        }
        if (aad == null || aad.isBlank()) {
            throw new EnvelopeCryptoException("Additional authenticated data (AAD) is required.");
        }

        KmsKeyProvider.GeneratedDataKey dataKey = kmsKeyProvider.generateDataKey(kmsContext);
        byte[] dek = dataKey.plaintextDek();
        if (dek == null || dek.length != DEK_LENGTH_BYTES) {
            throw new EnvelopeCryptoException("KMS provider returned invalid AES-256 DEK length.");
        }

        byte[] plaintextBytes = plaintext.getBytes(StandardCharsets.UTF_8);
        try {
            byte[] nonce = new byte[GCM_NONCE_LENGTH_BYTES];
            secureRandom.nextBytes(nonce);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(
                    Cipher.ENCRYPT_MODE,
                    new SecretKeySpec(dek, "AES"),
                    new GCMParameterSpec(GCM_TAG_LENGTH_BITS, nonce));
            cipher.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
            byte[] ciphertext = cipher.doFinal(plaintextBytes);

            return new EncryptedPayload(
                    dataKey.kmsKeyId(),
                    ALGORITHM,
                    Arrays.copyOf(dataKey.encryptedDek(), dataKey.encryptedDek().length),
                    nonce,
                    ciphertext);
        } catch (GeneralSecurityException ex) {
            throw new EnvelopeCryptoException("Authenticated AES-256-GCM encryption failed.", ex);
        } finally {
            Arrays.fill(dek, (byte) 0);
            Arrays.fill(plaintextBytes, (byte) 0);
        }
    }

    public String decrypt(
            EncryptedPayload payload, String aad, Map<String, String> kmsContext, KmsKeyProvider kmsKeyProvider) {
        if (payload == null
                || payload.nonce() == null
                || payload.nonce().length != GCM_NONCE_LENGTH_BYTES
                || payload.ciphertext() == null
                || payload.ciphertext().length == 0) {
            throw new EnvelopeCryptoException("Malformed encrypted payload.");
        }
        if (aad == null || aad.isBlank()) {
            throw new EnvelopeCryptoException("Additional authenticated data (AAD) is required for decryption.");
        }

        byte[] dek = kmsKeyProvider.decryptDataKey(payload.kmsKeyId(), payload.encryptedDek(), kmsContext);
        if (dek == null || dek.length != DEK_LENGTH_BYTES) {
            throw new EnvelopeCryptoException("KMS provider unwrapped invalid AES-256 DEK length.");
        }

        byte[] plaintextBytes = null;
        try {
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(
                    Cipher.DECRYPT_MODE,
                    new SecretKeySpec(dek, "AES"),
                    new GCMParameterSpec(GCM_TAG_LENGTH_BITS, payload.nonce()));
            cipher.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
            plaintextBytes = cipher.doFinal(payload.ciphertext());
            return new String(plaintextBytes, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException ex) {
            throw new EnvelopeCryptoException(
                    "Authenticated decryption failed (ciphertext/AAD tampering or key mismatch).", ex);
        } finally {
            Arrays.fill(dek, (byte) 0);
            if (plaintextBytes != null) {
                Arrays.fill(plaintextBytes, (byte) 0);
            }
        }
    }

    public EncryptedTokenPair encryptTokenPair(
            String accessToken,
            String accessAad,
            String refreshToken,
            String refreshAad,
            Map<String, String> kmsContext,
            KmsKeyProvider kmsKeyProvider) {
        if (accessToken == null || accessToken.isEmpty()) {
            throw new EnvelopeCryptoException("Access token must not be null or empty.");
        }
        KmsKeyProvider.GeneratedDataKey dataKey = kmsKeyProvider.generateDataKey(kmsContext);
        byte[] dek = dataKey.plaintextDek();
        if (dek == null || dek.length != DEK_LENGTH_BYTES) {
            throw new EnvelopeCryptoException("KMS provider returned invalid AES-256 DEK length.");
        }
        byte[] accessBytes = accessToken.getBytes(StandardCharsets.UTF_8);
        byte[] refreshBytes =
                (refreshToken != null && !refreshToken.isEmpty()) ? refreshToken.getBytes(StandardCharsets.UTF_8) : null;
        try {
            byte[] accessNonce = new byte[GCM_NONCE_LENGTH_BYTES];
            secureRandom.nextBytes(accessNonce);
            byte[] accessCiphertext = aesGcmEncrypt(dek, accessNonce, accessAad, accessBytes);

            byte[] refreshNonce = null;
            byte[] refreshCiphertext = null;
            if (refreshBytes != null) {
                refreshNonce = new byte[GCM_NONCE_LENGTH_BYTES];
                secureRandom.nextBytes(refreshNonce);
                refreshCiphertext = aesGcmEncrypt(dek, refreshNonce, refreshAad, refreshBytes);
            }
            return new EncryptedTokenPair(
                    dataKey.kmsKeyId(),
                    Arrays.copyOf(dataKey.encryptedDek(), dataKey.encryptedDek().length),
                    accessCiphertext,
                    accessNonce,
                    refreshCiphertext,
                    refreshNonce);
        } catch (GeneralSecurityException ex) {
            throw new EnvelopeCryptoException("Authenticated AES-256-GCM token pair encryption failed.", ex);
        } finally {
            Arrays.fill(dek, (byte) 0);
            Arrays.fill(accessBytes, (byte) 0);
            if (refreshBytes != null) {
                Arrays.fill(refreshBytes, (byte) 0);
            }
        }
    }

    private static byte[] aesGcmEncrypt(byte[] dek, byte[] nonce, String aad, byte[] plaintextBytes)
            throws GeneralSecurityException {
        if (aad == null || aad.isBlank()) {
            throw new EnvelopeCryptoException("Additional authenticated data (AAD) is required.");
        }
        Cipher cipher = Cipher.getInstance(ALGORITHM);
        cipher.init(
                Cipher.ENCRYPT_MODE,
                new SecretKeySpec(dek, "AES"),
                new GCMParameterSpec(GCM_TAG_LENGTH_BITS, nonce));
        cipher.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
        return cipher.doFinal(plaintextBytes);
    }

    public record EncryptedPayload(
            String kmsKeyId, String algorithm, byte[] encryptedDek, byte[] nonce, byte[] ciphertext) {}

    public record EncryptedTokenPair(
            String kmsKeyId,
            byte[] encryptedDek,
            byte[] accessCiphertext,
            byte[] accessNonce,
            byte[] refreshCiphertext,
            byte[] refreshNonce) {}
}
