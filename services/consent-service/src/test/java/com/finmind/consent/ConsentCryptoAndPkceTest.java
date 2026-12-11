package com.finmind.consent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finmind.common.web.FinMindApiException;
import com.finmind.consent.config.ConsentPolicyProperties;
import com.finmind.consent.crypto.AwsKmsKeyProvider;
import com.finmind.consent.crypto.EnvelopeCipher;
import com.finmind.consent.crypto.EnvelopeCryptoException;
import com.finmind.consent.crypto.KmsKeyProvider;
import com.finmind.consent.crypto.LocalDevKmsKeyProvider;
import com.finmind.consent.domain.ReadOnlyScopePolicy;
import com.finmind.consent.oauth.PkceS256Codec;
import com.finmind.consent.security.ServiceToServiceAuthVerifier;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.kms.KmsClient;
import software.amazon.awssdk.services.kms.model.DecryptRequest;
import software.amazon.awssdk.services.kms.model.DecryptResponse;
import software.amazon.awssdk.services.kms.model.GenerateDataKeyRequest;
import software.amazon.awssdk.services.kms.model.GenerateDataKeyResponse;

class ConsentCryptoAndPkceTest {

    private final EnvelopeCipher envelopeCipher = new EnvelopeCipher();
    private final PkceS256Codec pkceCodec = new PkceS256Codec();

    @Test
    void aes256GcmEnvelopeRoundTripUniqueNoncesAndKeyRotation() {
        InMemoryTestKmsProvider kms = new InMemoryTestKmsProvider();
        String secret = "oauth-access-token-fixture-value-12345";
        String aad = "user-1|conn-1|INDMONEY_MCP|access";
        Map<String, String> ctx = Map.of("userId", "user-1", "provider", "INDMONEY_MCP");

        EnvelopeCipher.EncryptedPayload first = envelopeCipher.encrypt(secret, aad, ctx, kms);
        EnvelopeCipher.EncryptedPayload second = envelopeCipher.encrypt(secret, aad, ctx, kms);

        assertThat(first.nonce()).hasSize(12);
        assertThat(second.nonce()).hasSize(12);
        assertThat(first.nonce()).isNotEqualTo(second.nonce());
        assertThat(first.ciphertext()).isNotEqualTo(second.ciphertext());
        assertThat(new String(first.ciphertext())).doesNotContain("oauth-access-token");

        // Rotate KEK -> existing v1 ciphertext still decrypts via kmsKeyId while new writes use v2
        kms.rotateActiveKey("kms-key-v2");
        EnvelopeCipher.EncryptedPayload afterRotation = envelopeCipher.encrypt(secret, aad, ctx, kms);
        assertThat(first.kmsKeyId()).isEqualTo("kms-key-v1");
        assertThat(afterRotation.kmsKeyId()).isEqualTo("kms-key-v2");
        assertThat(envelopeCipher.decrypt(first, aad, ctx, kms)).isEqualTo(secret);
        assertThat(envelopeCipher.decrypt(afterRotation, aad, ctx, kms)).isEqualTo(secret);
    }

    @Test
    void envelopeDecryptRejectsCiphertextTamperingAadMismatchAndWrongKey() {
        InMemoryTestKmsProvider kms = new InMemoryTestKmsProvider();
        String aad = "user-1|conn-1|INDMONEY_MCP|access";
        Map<String, String> ctx = Map.of("userId", "user-1");

        EnvelopeCipher.EncryptedPayload payload = envelopeCipher.encrypt("secret-token-value", aad, ctx, kms);

        // 1. Flip a bit in ciphertext -> GCM authentication tag must fail
        byte[] tampered = Arrays.copyOf(payload.ciphertext(), payload.ciphertext().length);
        tampered[0] ^= 0x01;
        EnvelopeCipher.EncryptedPayload tamperedPayload = new EnvelopeCipher.EncryptedPayload(
                payload.kmsKeyId(), payload.algorithm(), payload.encryptedDek(), payload.nonce(), tampered);
        assertThatThrownBy(() -> envelopeCipher.decrypt(tamperedPayload, aad, ctx, kms))
                .isInstanceOf(EnvelopeCryptoException.class);

        // 2. Transplant ciphertext to a different user's AAD -> must fail
        assertThatThrownBy(() -> envelopeCipher.decrypt(payload, "user-2|conn-1|INDMONEY_MCP|access", ctx, kms))
                .isInstanceOf(EnvelopeCryptoException.class);

        // 3. Decrypt with wrong KEK provider -> must fail
        InMemoryTestKmsProvider otherKms = new InMemoryTestKmsProvider();
        assertThatThrownBy(() -> envelopeCipher.decrypt(payload, aad, ctx, otherKms))
                .isInstanceOf(EnvelopeCryptoException.class);
    }

    @Test
    void pkceS256MatchesRfc7636VectorAndValidatesRedirectAllowlist() {
        // RFC 7636 Appendix B test vector
        String rfcVerifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
        String expectedChallenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
        assertThat(pkceCodec.deriveCodeChallengeS256(rfcVerifier)).isEqualTo(expectedChallenge);

        String state1 = pkceCodec.generateOpaqueState();
        String state2 = pkceCodec.generateOpaqueState();
        assertThat(state1).isNotEqualTo(state2);
        assertThat(pkceCodec.sha256Hex(state1)).hasSize(64);

        List<String> allowlist = List.of(
                "http://localhost:5173/settings/connections/callback",
                "https://app.finmind.app/settings/connections/callback");
        assertThat(pkceCodec.validateRedirectUri("https://app.finmind.app/settings/connections/callback", allowlist))
                .isEqualTo("https://app.finmind.app/settings/connections/callback");

        assertThatThrownBy(() -> pkceCodec.validateRedirectUri("https://evil.example/callback", allowlist))
                .isInstanceOf(FinMindApiException.class)
                .extracting(e -> ((FinMindApiException) e).getErrorCode())
                .isEqualTo("REDIRECT_URI_NOT_ALLOWED");

        assertThatThrownBy(() -> pkceCodec.validateRedirectUri("http://app.finmind.app/callback", allowlist))
                .isInstanceOf(FinMindApiException.class);

        assertThatThrownBy(() -> pkceCodec.validateRedirectUri(
                        "https://app.finmind.app/settings/connections/callback#frag", allowlist))
                .isInstanceOf(FinMindApiException.class);
    }

    @Test
    void readOnlyScopePolicyAllowsReadScopesAndRejectsWriteOrTradeScopes() {
        assertThat(ReadOnlyScopePolicy.validateAndNormalize(List.of("portfolio:read", "market:read")))
                .containsExactly("portfolio:read", "market:read");

        assertThatThrownBy(() -> ReadOnlyScopePolicy.validateAndNormalize(List.of("portfolio:read", "insights:write")))
                .isInstanceOf(FinMindApiException.class)
                .satisfies(ex -> {
                    FinMindApiException apiEx = (FinMindApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(apiEx.getErrorCode()).isEqualTo("SCOPE_VIOLATION_WRITE_FORBIDDEN");
                });

        assertThatThrownBy(() -> ReadOnlyScopePolicy.validateAndNormalize(List.of("orders:trade")))
                .isInstanceOf(FinMindApiException.class)
                .extracting(ex -> ((FinMindApiException) ex).getErrorCode())
                .isEqualTo("SCOPE_VIOLATION_WRITE_FORBIDDEN");
    }

    @Test
    void localDevKmsProviderAndAwsKmsProviderEnvelopeRoundTripWithoutRealAwsCalls() {
        ConsentPolicyProperties props = new ConsentPolicyProperties();
        props.getKms().setKeyId("local-kek-v1");
        LocalDevKmsKeyProvider localKms = new LocalDevKmsKeyProvider(props);
        Map<String, String> ctx = Map.of("service", "consent-service", "userId", "u-1");

        EnvelopeCipher.EncryptedPayload encV1 = envelopeCipher.encrypt("tok-local-1", "aad-1", ctx, localKms);
        localKms.rotateKey("local-kek-v2");
        EnvelopeCipher.EncryptedPayload encV2 = envelopeCipher.encrypt("tok-local-2", "aad-2", ctx, localKms);

        assertThat(envelopeCipher.decrypt(encV1, "aad-1", ctx, localKms)).isEqualTo("tok-local-1");
        assertThat(envelopeCipher.decrypt(encV2, "aad-2", ctx, localKms)).isEqualTo("tok-local-2");
        assertThatThrownBy(() -> envelopeCipher.decrypt(encV1, "aad-1", Map.of("userId", "wrong-ctx"), localKms))
                .isInstanceOf(EnvelopeCryptoException.class);

        // Verify AwsKmsKeyProvider delegates GenerateDataKey and Decrypt cleanly using mocked AWS SDK v2 client
        byte[] fakeDek = new byte[32];
        new SecureRandom().nextBytes(fakeDek);
        byte[] fakeWrapped = "wrapped-dek-blob".getBytes();
        KmsClient mockAwsKms = Mockito.mock(KmsClient.class);
        Mockito.when(mockAwsKms.generateDataKey(Mockito.any(GenerateDataKeyRequest.class)))
                .thenReturn(GenerateDataKeyResponse.builder()
                        .keyId("arn:aws:kms:ap-south-1:000000000000:key/test-cmk")
                        .plaintext(SdkBytes.fromByteArray(fakeDek))
                        .ciphertextBlob(SdkBytes.fromByteArray(fakeWrapped))
                        .build());
        Mockito.when(mockAwsKms.decrypt(Mockito.any(DecryptRequest.class)))
                .thenReturn(DecryptResponse.builder()
                        .plaintext(SdkBytes.fromByteArray(fakeDek))
                        .build());

        AwsKmsKeyProvider awsProvider =
                new AwsKmsKeyProvider(mockAwsKms, "arn:aws:kms:ap-south-1:000000000000:key/test-cmk");
        EnvelopeCipher.EncryptedPayload awsEnc = envelopeCipher.encrypt("tok-aws-fixture", "aad-aws", ctx, awsProvider);
        assertThat(awsEnc.kmsKeyId()).contains("arn:aws:kms:");
        assertThat(envelopeCipher.decrypt(awsEnc, "aad-aws", ctx, awsProvider)).isEqualTo("tok-aws-fixture");
    }

    @Test
    void serviceToServiceAuthVerifierEnforcesAllowlistHmacAndReplayWindow() {
        Instant fixedNow = Instant.parse("2026-12-11T10:00:00Z");
        Clock fixedClock = Clock.fixed(fixedNow, ZoneOffset.UTC);
        ConsentPolicyProperties props = new ConsentPolicyProperties();
        props.getInternalAuth().setPortfolioServiceSecret("test-shared-secret-32-bytes-long!");
        ServiceToServiceAuthVerifier verifier = new ServiceToServiceAuthVerifier(props, fixedClock);

        long ts = fixedNow.getEpochSecond();
        String path = "/internal/v1/connections/indmoney/access-token";
        String validSig = ServiceToServiceAuthVerifier.signRequest(
                "portfolio-service", ts, "POST", path, "test-shared-secret-32-bytes-long!");

        assertThat(verifier.verifyPortfolioServiceCaller("portfolio-service", String.valueOf(ts), validSig, "POST", path))
                .isEqualTo("portfolio-service");

        // Non-allowlisted service rejected
        String newsSig = ServiceToServiceAuthVerifier.signRequest(
                "news-service", ts, "POST", path, "test-shared-secret-32-bytes-long!");
        assertThatThrownBy(() -> verifier.verifyPortfolioServiceCaller(
                        "news-service", String.valueOf(ts), newsSig, "POST", path))
                .isInstanceOf(FinMindApiException.class)
                .extracting(e -> ((FinMindApiException) e).getErrorCode())
                .isEqualTo("SERVICE_AUTH_FORBIDDEN");

        // Expired timestamp rejected
        long staleTs = ts - 300;
        String staleSig = ServiceToServiceAuthVerifier.signRequest(
                "portfolio-service", staleTs, "POST", path, "test-shared-secret-32-bytes-long!");
        assertThatThrownBy(() -> verifier.verifyPortfolioServiceCaller(
                        "portfolio-service", String.valueOf(staleTs), staleSig, "POST", path))
                .isInstanceOf(FinMindApiException.class)
                .extracting(e -> ((FinMindApiException) e).getErrorCode())
                .isEqualTo("SERVICE_AUTH_EXPIRED");
    }

    private static final class InMemoryTestKmsProvider implements KmsKeyProvider {
        private final SecureRandom random = new SecureRandom();
        private final Map<String, byte[]> keks = new HashMap<>();
        private String activeKeyId = "kms-key-v1";

        InMemoryTestKmsProvider() {
            rotateActiveKey("kms-key-v1");
        }

        void rotateActiveKey(String newKeyId) {
            byte[] kek = new byte[32];
            random.nextBytes(kek);
            keks.put(newKeyId, kek);
            this.activeKeyId = newKeyId;
        }

        @Override
        public GeneratedDataKey generateDataKey(Map<String, String> encryptionContext) {
            byte[] dek = new byte[32];
            random.nextBytes(dek);
            byte[] iv = new byte[12];
            random.nextBytes(iv);
            try {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keks.get(activeKeyId), "AES"), new GCMParameterSpec(128, iv));
                byte[] wrapped = cipher.doFinal(dek);
                byte[] combined = new byte[iv.length + wrapped.length];
                System.arraycopy(iv, 0, combined, 0, iv.length);
                System.arraycopy(wrapped, 0, combined, iv.length, wrapped.length);
                return new GeneratedDataKey(activeKeyId, dek, combined);
            } catch (GeneralSecurityException ex) {
                throw new EnvelopeCryptoException("Test KEK wrap failed", ex);
            }
        }

        @Override
        public byte[] decryptDataKey(String kmsKeyId, byte[] encryptedDek, Map<String, String> encryptionContext) {
            byte[] kek = keks.get(kmsKeyId);
            if (kek == null) {
                throw new EnvelopeCryptoException("Unknown KMS key ID");
            }
            byte[] iv = Arrays.copyOfRange(encryptedDek, 0, 12);
            byte[] wrapped = Arrays.copyOfRange(encryptedDek, 12, encryptedDek.length);
            try {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(kek, "AES"), new GCMParameterSpec(128, iv));
                return cipher.doFinal(wrapped);
            } catch (GeneralSecurityException ex) {
                throw new EnvelopeCryptoException("Test KEK unwrap failed", ex);
            }
        }

        @Override
        public String activeKeyId() {
            return activeKeyId;
        }
    }
}
