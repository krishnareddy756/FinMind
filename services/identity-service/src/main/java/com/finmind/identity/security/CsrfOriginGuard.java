package com.finmind.identity.security;

import com.finmind.common.web.FinMindApiException;
import com.finmind.identity.config.AuthPolicyProperties;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * M2 Gate 1 CSRF verification for cookie-authenticated endpoints (/api/v1/auth/refresh, /api/v1/auth/logout):
 * requires custom X-Requested-With header AND Origin (or fallback Referer) matching allowed origins.
 */
@Component
public class CsrfOriginGuard {

    public static final String X_REQUESTED_WITH_HEADER = "X-Requested-With";

    private final AuthPolicyProperties properties;

    public CsrfOriginGuard(AuthPolicyProperties properties) {
        this.properties = properties;
    }

    public void verifyCsrf(HttpServletRequest request) {
        String requestedWith = request.getHeader(X_REQUESTED_WITH_HEADER);
        if (requestedWith == null || requestedWith.isBlank()) {
            throw new FinMindApiException(
                    HttpStatus.FORBIDDEN,
                    "CSRF_VALIDATION_FAILED",
                    "Missing required X-Requested-With CSRF protection header.",
                    false);
        }

        List<String> allowedOrigins = properties.allowedOriginList();
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (origin != null && !origin.isBlank()) {
            if (!allowedOrigins.contains(origin.trim())) {
                throw new FinMindApiException(
                        HttpStatus.FORBIDDEN,
                        "CSRF_VALIDATION_FAILED",
                        "Request Origin is not permitted for cookie-authenticated operations.",
                        false);
            }
            return;
        }

        String referer = request.getHeader(HttpHeaders.REFERER);
        if (referer != null && !referer.isBlank()) {
            String refererOrigin = extractOrigin(referer);
            if (refererOrigin != null && allowedOrigins.contains(refererOrigin)) {
                return;
            }
            throw new FinMindApiException(
                    HttpStatus.FORBIDDEN,
                    "CSRF_VALIDATION_FAILED",
                    "Request Referer origin is not permitted for cookie-authenticated operations.",
                    false);
        }

        throw new FinMindApiException(
                HttpStatus.FORBIDDEN,
                "CSRF_VALIDATION_FAILED",
                "Missing Origin or Referer header on cookie-authenticated operation.",
                false);
    }

    private static String extractOrigin(String url) {
        try {
            URI uri = URI.create(url.trim());
            if (uri.getScheme() == null || uri.getHost() == null) {
                return null;
            }
            int port = uri.getPort();
            return port == -1
                    ? uri.getScheme() + "://" + uri.getHost()
                    : uri.getScheme() + "://" + uri.getHost() + ":" + port;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
