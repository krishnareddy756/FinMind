package com.finmind.consent.crypto;

import com.finmind.consent.config.ConsentPolicyProperties;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.kms.KmsClient;
import software.amazon.awssdk.services.kms.model.DataKeySpec;
import software.amazon.awssdk.services.kms.model.DecryptRequest;
import software.amazon.awssdk.services.kms.model.DecryptResponse;
import software.amazon.awssdk.services.kms.model.GenerateDataKeyRequest;
import software.amazon.awssdk.services.kms.model.GenerateDataKeyResponse;

/**
 * Production AWS KMS envelope-encryption provider confined strictly to consent-service (ADR-008 / A-SEC-09).
 * Uses AWS DefaultCredentialsProvider (ECS Task IAM Role) — never hardcodes AWS credentials or CMK ARNs.
 * Activated ONLY when finmind.kms.provider=aws (inactive in local dev/CI so zero AWS calls occur during M3).
 */
@Component
@ConditionalOnProperty(name = "finmind.kms.provider", havingValue = "aws")
public class AwsKmsKeyProvider implements KmsKeyProvider {

    private final KmsClient kmsClient;
    private final String configuredKeyId;

    public AwsKmsKeyProvider(ConsentPolicyProperties properties) {
        this(
                KmsClient.builder()
                        .region(Region.of(properties.getKms().getAwsRegion()))
                        .build(),
                properties.getKms().getKeyId());
    }

    public AwsKmsKeyProvider(KmsClient kmsClient, String configuredKeyId) {
        if (configuredKeyId == null || configuredKeyId.isBlank()) {
            throw new EnvelopeCryptoException("AWS KMS key ARN/ID (FINMIND_KMS_KEY_ID) must be configured.");
        }
        this.kmsClient = kmsClient;
        this.configuredKeyId = configuredKeyId.trim();
    }

    @Override
    public GeneratedDataKey generateDataKey(Map<String, String> encryptionContext) {
        try {
            GenerateDataKeyRequest.Builder builder = GenerateDataKeyRequest.builder()
                    .keyId(configuredKeyId)
                    .keySpec(DataKeySpec.AES_256);
            if (encryptionContext != null && !encryptionContext.isEmpty()) {
                builder.encryptionContext(encryptionContext);
            }
            GenerateDataKeyResponse response = kmsClient.generateDataKey(builder.build());
            return new GeneratedDataKey(
                    response.keyId(),
                    response.plaintext().asByteArray(),
                    response.ciphertextBlob().asByteArray());
        } catch (RuntimeException ex) {
            throw new EnvelopeCryptoException("AWS KMS GenerateDataKey operation failed.", ex);
        }
    }

    @Override
    public byte[] decryptDataKey(String kmsKeyId, byte[] encryptedDek, Map<String, String> encryptionContext) {
        try {
            DecryptRequest.Builder builder = DecryptRequest.builder()
                    .keyId(kmsKeyId != null && !kmsKeyId.isBlank() ? kmsKeyId : configuredKeyId)
                    .ciphertextBlob(SdkBytes.fromByteArray(encryptedDek));
            if (encryptionContext != null && !encryptionContext.isEmpty()) {
                builder.encryptionContext(encryptionContext);
            }
            DecryptResponse response = kmsClient.decrypt(builder.build());
            return response.plaintext().asByteArray();
        } catch (RuntimeException ex) {
            throw new EnvelopeCryptoException("AWS KMS Decrypt operation failed.", ex);
        }
    }

    @Override
    public String activeKeyId() {
        return configuredKeyId;
    }
}
