package com.finmind.consent.crypto;

import com.finmind.consent.config.ConsentPolicyProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Local development & testing KEK provider implementing KmsKeyProvider with in-memory CSPRNG AES-256 KEKs
 * and multi-key rotation support. Strictly for local dev/CI — production uses AwsKmsKeyProvider via IAM role.
 */
@Component
@ConditionalOnProperty(name = "finmind.kms.provider", havingValue = "local", matchIfMissing = true)
public class LocalDevKmsKeyProvider implements KmsKeyProvider {

    private static final Logger log = LoggerFactory.getLogger(LocalDevKmsKeyProvider.class);
    private static final int KEK_BYTES = 32;
    private static final int WRAP_IV_BYTES = 12;

    private final SecureRandom secureRandom = new SecureRandom();
    private final Map<String, byte[]> kekRing = new ConcurrentHashMap<>();
    private volatile String activeKeyId;

    public LocalDevKmsKeyProvider(ConsentPolicyProperties properties) {
        String configuredKeyId = properties.getKms().getKeyId();
        String initialId = (configuredKeyId == null || configuredKeyId.isBlank()) ? "local-dev-kek-v1" : configuredKeyId.trim();
        rotateKey(initialId);
        log.warn("Initialized LocalDevKmsKeyProvider with ephemeral in-memory KEK (keyId={}) for local dev/test only", initialId);
    }

    public synchronized void rotateKey(String newKeyId) {
        if (newKeyId == null || newKeyId.isBlank()) {
            throw new EnvelopeCryptoException("KMS key ID must not be blank.");
        }
        byte[] kek = new byte[KEK_BYTES];
        secureRandom.nextBytes(kek);
        kekRing.put(newKeyId.trim(), kek);
        this.activeKeyId = newKeyId.trim();
    }

    @Override
    public GeneratedDataKey generateDataKey(Map<String, String> encryptionContext) {
        String keyId = this.activeKeyId;
        byte[] kek = kekRing.get(keyId);
        if (kek == null) {
            throw new EnvelopeCryptoException("Active local KMS key is unavailable.");
        }
        byte[] dek = new byte[EnvelopeCipher.DEK_LENGTH_BYTES];
        secureRandom.nextBytes(dek);
        byte[] wrapIv = new byte[WRAP_IV_BYTES];
        secureRandom.nextBytes(wrapIv);

        try {
            Cipher cipher = Cipher.getInstance(EnvelopeCipher.ALGORITHM);
            cipher.init(
                    Cipher.ENCRYPT_MODE,
                    new SecretKeySpec(kek, "AES"),
                    new GCMParameterSpec(EnvelopeCipher.GCM_TAG_LENGTH_BITS, wrapIv));
            byte[] contextAad = canonicalContext(keyId, encryptionContext);
            cipher.updateAAD(contextAad);
            byte[] wrapped = cipher.doFinal(dek);
            byte[] combined = new byte[wrapIv.length + wrapped.length];
            System.arraycopy(wrapIv, 0, combined, 0, wrapIv.length);
            System.arraycopy(wrapped, 0, combined, wrapIv.length, wrapped.length);
            return new GeneratedDataKey(keyId, dek, combined);
        } catch (GeneralSecurityException ex) {
            Arrays.fill(dek, (byte) 0);
            throw new EnvelopeCryptoException("Local KMS data-key wrapping failed.", ex);
        }
    }

    @Override
    public byte[] decryptDataKey(String kmsKeyId, byte[] encryptedDek, Map<String, String> encryptionContext) {
        if (kmsKeyId == null || encryptedDek == null || encryptedDek.length <= WRAP_IV_BYTES) {
            throw new EnvelopeCryptoException("Invalid wrapped data key payload.");
        }
        byte[] kek = kekRing.get(kmsKeyId);
        if (kek == null) {
            throw new EnvelopeCryptoException("Unknown KMS key identifier for decryption.");
        }
        byte[] wrapIv = Arrays.copyOfRange(encryptedDek, 0, WRAP_IV_BYTES);
        byte[] wrapped = Arrays.copyOfRange(encryptedDek, WRAP_IV_BYTES, encryptedDek.length);
        try {
            Cipher cipher = Cipher.getInstance(EnvelopeCipher.ALGORITHM);
            cipher.init(
                    Cipher.DECRYPT_MODE,
                    new SecretKeySpec(kek, "AES"),
                    new GCMParameterSpec(EnvelopeCipher.GCM_TAG_LENGTH_BITS, wrapIv));
            cipher.updateAAD(canonicalContext(kmsKeyId, encryptionContext));
            return cipher.doFinal(wrapped);
        } catch (GeneralSecurityException ex) {
            throw new EnvelopeCryptoException("Local KMS data-key unwrapping failed (key or context mismatch).", ex);
        }
    }

    @Override
    public String activeKeyId() {
        return activeKeyId;
    }

    private static byte[] canonicalContext(String keyId, Map<String, String> encryptionContext) {
        StringBuilder sb = new StringBuilder("kms=").append(keyId);
        if (encryptionContext != null && !encryptionContext.isEmpty()) {
            new TreeMap<>(encryptionContext).forEach((k, v) -> sb.append('|').append(k).append('=').append(v));
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }
}
