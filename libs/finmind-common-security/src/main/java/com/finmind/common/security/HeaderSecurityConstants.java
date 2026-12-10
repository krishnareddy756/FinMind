package com.finmind.common.security;

import java.util.List;

/**
 * Untrusted client headers that api-gateway strips unconditionally and downstream services
 * must never trust for identity or authorization (ADR-007, BR-01, Spike 4).
 */
public final class HeaderSecurityConstants {

    private HeaderSecurityConstants() {}

    public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    public static final String SERVICE_AUTH_HEADER = "X-Service-Auth";

    public static final List<String> UNTRUSTED_CLIENT_HEADERS = List.of(
            "X-User-Id",
            "X-User-Roles",
            "X-Email-Verified",
            "X-Forwarded-User",
            "X-Internal-Service",
            "X-Internal-Role",
            "X-Service-Auth");
}
