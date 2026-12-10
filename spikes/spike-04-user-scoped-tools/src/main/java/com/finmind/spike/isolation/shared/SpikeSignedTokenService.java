package com.finmind.spike.isolation.shared;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Minimal signed bearer token helper used strictly for Spike 4 inter-service
 * identity propagation tests (simulating a signed JWT issued by identity-service).
 * Never allows unsigned X-User-Id header spoofing.
 */
public final class SpikeSignedTokenService {

    private static final String HMAC_ALG = "HmacSHA256";
    private final byte[] signingKey;

    public SpikeSignedTokenService(String signingSecret) {
        this.signingKey = signingSecret.getBytes(StandardCharsets.UTF_8);
    }

    public String issueToken(String userId) {
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(userId.getBytes(StandardCharsets.UTF_8));
        String signature = sign(payload);
        return payload + "." + signature;
    }

    public String verifyAndExtractUserId(String token) {
        if (token == null || !token.contains(".")) {
            throw new IllegalArgumentException("Malformed bearer token");
        }
        String[] parts = token.split("\\.");
        if (parts.length != 2) {
            throw new IllegalArgumentException("Malformed bearer token");
        }
        String expectedSig = sign(parts[0]);
        if (!MessageDigest.isEqual(
                expectedSig.getBytes(StandardCharsets.UTF_8),
                parts[1].getBytes(StandardCharsets.UTF_8))) {
            throw new IllegalArgumentException("Invalid token signature");
        }
        return new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
    }

    private String sign(String payload) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALG);
            mac.init(new SecretKeySpec(signingKey, HMAC_ALG));
            byte[] raw = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        } catch (Exception e) {
            throw new IllegalStateException("HMAC signing failed", e);
        }
    }
}
