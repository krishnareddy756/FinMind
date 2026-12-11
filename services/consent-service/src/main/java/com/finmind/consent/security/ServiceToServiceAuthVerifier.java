package com.finmind.consent.security;

import com.finmind.common.web.FinMindApiException;
import com.finmind.consent.config.ConsentPolicyProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Set;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Strong HMAC-SHA256 service-to-service caller authentication for high-privilege /internal/v1/connections/**
 * token-broker endpoints (ADR-008 / A-SEC-06). Allowlists strictly 'portfolio-service' with replay-window enforcement.
 */
@Component
public class ServiceToServiceAuthVerifier {

    public static final String HEADER_SERVICE_ID = "X-Service-Id";
    public static final String HEADER_SERVICE_TIMESTAMP = "X-Service-Timestamp";
    public static final String HEADER_SERVICE_AUTH = "X-Service-Auth";
    public static final String ALLOWED_TOKEN_BROKER_CALLER = "portfolio-service";

    private static final Set<String> ALLOWLISTED_CALLERS = Set.of(ALLOWED_TOKEN_BROKER_CALLER);
    private static final Logger log = LoggerFactory.getLogger(ServiceToServiceAuthVerifier.class);

    private final byte[] portfolioSharedSecret;
    private final long maxClockSkewSeconds;
    private final Clock clock;

    public ServiceToServiceAuthVerifier(ConsentPolicyProperties properties, Clock clock) {
        this.clock = clock;
        this.maxClockSkewSeconds = properties.getInternalAuth().getMaxClockSkewSeconds();
        String configured = properties.getInternalAuth().getPortfolioServiceSecret();
        if (configured != null && !configured.isBlank()) {
            this.portfolioSharedSecret = configured.trim().getBytes(StandardCharsets.UTF_8);
        } else {
            byte[] ephemeral = new byte[32];
            new SecureRandom().nextBytes(ephemeral);
            this.portfolioSharedSecret = ephemeral;
            log.warn("FINMIND_INTERNAL_PORTFOLIO_SECRET not configured; generated ephemeral in-memory secret for local/test isolation");
        }
    }

    public String verifyPortfolioServiceCaller(
            String serviceId, String timestampHeader, String signatureHeader, String httpMethod, String requestPath) {
        if (serviceId == null || !ALLOWLISTED_CALLERS.contains(serviceId.trim())) {
            throw new FinMindApiException(
                    HttpStatus.FORBIDDEN,
                    "SERVICE_AUTH_FORBIDDEN",
                    "Calling service is not authorized to access the consent-service token broker.",
                    false);
        }
        if (timestampHeader == null || timestampHeader.isBlank() || signatureHeader == null || signatureHeader.isBlank()) {
            throw new FinMindApiException(
                    HttpStatus.FORBIDDEN,
                    "SERVICE_AUTH_INVALID",
                    "Missing required service-to-service authentication headers.",
                    false);
        }
        long timestampSeconds;
        try {
            timestampSeconds = Long.parseLong(timestampHeader.trim());
        } catch (NumberFormatException ex) {
            throw new FinMindApiException(
                    HttpStatus.FORBIDDEN,
                    "SERVICE_AUTH_INVALID",
                    "Malformed X-Service-Timestamp header.",
                    false);
        }
        long nowSeconds = clock.instant().getEpochSecond();
        if (Math.abs(nowSeconds - timestampSeconds) > maxClockSkewSeconds) {
            throw new FinMindApiException(
                    HttpStatus.FORBIDDEN,
                    "SERVICE_AUTH_EXPIRED",
                    "Service authentication signature timestamp outside allowed replay window.",
                    false);
        }

        String canonical = serviceId.trim() + "|" + timestampSeconds + "|" + httpMethod.toUpperCase() + "|" + requestPath;
        byte[] expected = computeHmacSha256(canonical, portfolioSharedSecret);
        byte[] provided;
        try {
            provided = HexFormat.of().parseHex(signatureHeader.trim().toLowerCase());
        } catch (IllegalArgumentException ex) {
            throw new FinMindApiException(
                    HttpStatus.FORBIDDEN, "SERVICE_AUTH_INVALID", "Malformed service authentication signature.", false);
        }
        if (!MessageDigest.isEqual(expected, provided)) {
            throw new FinMindApiException(
                    HttpStatus.FORBIDDEN,
                    "SERVICE_AUTH_INVALID",
                    "Invalid service-to-service authentication signature.",
                    false);
        }
        return serviceId.trim();
    }

    public static String signRequest(
            String serviceId, long epochSeconds, String httpMethod, String requestPath, String sharedSecret) {
        String canonical = serviceId + "|" + epochSeconds + "|" + httpMethod.toUpperCase() + "|" + requestPath;
        byte[] mac = computeHmacSha256(canonical, sharedSecret.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(mac);
    }

    private static byte[] computeHmacSha256(String data, byte[] keyBytes) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(keyBytes, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HmacSHA256 unavailable", ex);
        }
    }
}
