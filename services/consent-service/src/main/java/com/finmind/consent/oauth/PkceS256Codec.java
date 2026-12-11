package com.finmind.consent.oauth;

import com.finmind.common.web.FinMindApiException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Cryptographic OAuth 2.1 PKCE (RFC 7636 S256), opaque state, and redirect-URI allowlist validator
 * confined strictly to consent-service (PORT-01, MCP-02, PF-04).
 */
@Component
public class PkceS256Codec {

    private static final int STATE_ENTROPY_BYTES = 32;
    private static final int VERIFIER_ENTROPY_BYTES = 64;

    private final SecureRandom secureRandom = new SecureRandom();

    public String generateOpaqueState() {
        byte[] bytes = new byte[STATE_ENTROPY_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public String generateCodeVerifier() {
        byte[] bytes = new byte[VERIFIER_ENTROPY_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public String deriveCodeChallengeS256(String codeVerifier) {
        if (codeVerifier == null || codeVerifier.length() < 43 || codeVerifier.length() > 128) {
            throw new IllegalArgumentException("RFC 7636 PKCE code_verifier must be 43..128 characters.");
        }
        byte[] digest = sha256(codeVerifier.getBytes(StandardCharsets.US_ASCII));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    }

    public String sha256Hex(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Value to hash must not be blank.");
        }
        return HexFormat.of().formatHex(sha256(value.getBytes(StandardCharsets.UTF_8)));
    }

    public String validateRedirectUri(String redirectUri, List<String> allowedRedirectUris) {
        if (redirectUri == null || redirectUri.isBlank()) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "OAuth redirect_uri is required.", false);
        }
        URI parsed;
        try {
            parsed = URI.create(redirectUri.trim());
        } catch (IllegalArgumentException ex) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Malformed OAuth redirect_uri.", false);
        }
        if (!parsed.isAbsolute()
                || parsed.getRawFragment() != null
                || parsed.getRawUserInfo() != null
                || parsed.getHost() == null) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "OAuth redirect_uri must be an absolute URI without fragments or userinfo.",
                    false);
        }
        String scheme = parsed.getScheme();
        boolean isLocalHttp = "http".equalsIgnoreCase(scheme)
                && ("localhost".equalsIgnoreCase(parsed.getHost()) || "127.0.0.1".equals(parsed.getHost()));
        if (!"https".equalsIgnoreCase(scheme) && !isLocalHttp) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "OAuth redirect_uri must use HTTPS (or localhost HTTP for local development only).",
                    false);
        }
        if (allowedRedirectUris == null
                || allowedRedirectUris.stream().noneMatch(allowed -> allowed != null && allowed.trim().equals(redirectUri.trim()))) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST,
                    "REDIRECT_URI_NOT_ALLOWED",
                    "OAuth redirect_uri is not present in the configured allowlist.",
                    false);
        }
        return redirectUri.trim();
    }

    private static byte[] sha256(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }
}
