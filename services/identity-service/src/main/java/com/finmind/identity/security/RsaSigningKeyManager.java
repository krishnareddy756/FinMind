package com.finmind.identity.security;

import com.finmind.identity.config.AuthPolicyProperties;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * RSA-2048 signing key lifecycle manager (ADR-007 / M2 Gate 1).
 * Loads private signing key from external configuration (env/Secrets Manager) outside source control,
 * or generates an ephemeral in-memory RSA-2048 keypair strictly for local dev/testing.
 * Supports safe key rotation by retaining prior public verification keys in the published JWKS.
 */
@Component
public class RsaSigningKeyManager {

    private static final Logger log = LoggerFactory.getLogger(RsaSigningKeyManager.class);

    private final AtomicReference<RSAKey> activeSigningKey = new AtomicReference<>();
    private final CopyOnWriteArrayList<RSAKey> previousPublicKeys = new CopyOnWriteArrayList<>();

    public RsaSigningKeyManager(AuthPolicyProperties properties) {
        AuthPolicyProperties.JwtKeyProperties jwtCfg = properties.getJwt();
        if (jwtCfg.getPrivateKeyPem() != null && !jwtCfg.getPrivateKeyPem().isBlank()) {
            activeSigningKey.set(loadPrivateKeyFromPem(jwtCfg.getPrivateKeyPem(), jwtCfg.getKeyId()));
            log.info("Loaded configured RSA-2048 signing key (kid={})", jwtCfg.getKeyId());
        } else {
            activeSigningKey.set(generateRsa2048Key(jwtCfg.getKeyId()));
            log.warn(
                    "JWT_SIGNING_PRIVATE_KEY_PEM not configured; generated ephemeral in-memory RSA-2048 keypair (kid={}) for local dev/test only",
                    jwtCfg.getKeyId());
        }
        if (jwtCfg.getPreviousPublicKeysJwks() != null && !jwtCfg.getPreviousPublicKeysJwks().isBlank()) {
            try {
                JWKSet prevSet = JWKSet.parse(jwtCfg.getPreviousPublicKeysJwks());
                for (JWK jwk : prevSet.getKeys()) {
                    if (jwk instanceof RSAKey rsa) {
                        previousPublicKeys.add(rsa.toPublicJWK());
                    }
                }
            } catch (Exception ex) {
                throw new IllegalStateException("Failed to parse JWT_PREVIOUS_PUBLIC_KEYS_JWKS", ex);
            }
        }
    }

    public RSAKey getActiveSigningKey() {
        return activeSigningKey.get();
    }

    /**
     * Rotates the active RSA-2048 signing key while retaining the previous public key in JWKS
     * so already-issued access tokens remain valid until expiry (ADR-007).
     */
    public synchronized RSAKey rotateKey(String newKeyId) {
        String kid = (newKeyId == null || newKeyId.isBlank())
                ? "finmind-rs256-" + UUID.randomUUID().toString().substring(0, 8)
                : newKeyId;
        RSAKey oldKey = activeSigningKey.get();
        if (oldKey != null) {
            previousPublicKeys.add(0, oldKey.toPublicJWK());
            while (previousPublicKeys.size() > 3) {
                previousPublicKeys.remove(previousPublicKeys.size() - 1);
            }
        }
        RSAKey next = generateRsa2048Key(kid);
        activeSigningKey.set(next);
        log.info("Rotated RSA-2048 signing key (newKid={}, retainedPublicKeys={})", kid, previousPublicKeys.size());
        return next;
    }

    /** Returns strictly public JWK Set (zero private key exponents ever exposed). */
    public JWKSet getPublicJwkSet() {
        List<JWK> keys = new ArrayList<>();
        keys.add(activeSigningKey.get().toPublicJWK());
        keys.addAll(previousPublicKeys);
        return new JWKSet(keys);
    }

    public List<RSAKey> getVerificationPublicKeys() {
        List<RSAKey> keys = new ArrayList<>();
        keys.add(activeSigningKey.get().toPublicJWK());
        keys.addAll(previousPublicKeys);
        return keys;
    }

    private static RSAKey generateRsa2048Key(String keyId) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair pair = generator.generateKeyPair();
            return new RSAKey.Builder((RSAPublicKey) pair.getPublic())
                    .privateKey(pair.getPrivate())
                    .keyUse(KeyUse.SIGNATURE)
                    .algorithm(JWSAlgorithm.RS256)
                    .keyID(keyId)
                    .build();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate RSA-2048 signing key", ex);
        }
    }

    private static RSAKey loadPrivateKeyFromPem(String pem, String keyId) {
        try {
            String normalized = pem.replace("\\n", "\n")
                    .replace("-----BEGIN PRIVATE KEY-----", "")
                    .replace("-----END PRIVATE KEY-----", "")
                    .replaceAll("\\s+", "");
            byte[] der = Base64.getDecoder().decode(normalized);
            KeyFactory kf = KeyFactory.getInstance("RSA");
            RSAPrivateCrtKey privateKey = (RSAPrivateCrtKey) kf.generatePrivate(new PKCS8EncodedKeySpec(der));
            RSAPublicKey publicKey = (RSAPublicKey)
                    kf.generatePublic(new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent()));
            return new RSAKey.Builder(publicKey)
                    .privateKey(privateKey)
                    .keyUse(KeyUse.SIGNATURE)
                    .algorithm(JWSAlgorithm.RS256)
                    .keyID(keyId)
                    .build();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to load PKCS#8 RSA private key from configuration", ex);
        }
    }
}
