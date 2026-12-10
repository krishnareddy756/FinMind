package com.finmind.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Ensures every HTTP request has a valid UUIDv4 X-Correlation-Id in SLF4J MDC and response headers (A-ERR-11).
 */
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String HEADER_NAME = "X-Correlation-Id";
    public static final String MDC_KEY = "correlationId";
    public static final String REQUEST_ATTR = "finmind.correlationId";

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain)
            throws ServletException, IOException {
        UUID correlationId = parseOrGenerate(request.getHeader(HEADER_NAME));
        request.setAttribute(REQUEST_ATTR, correlationId);
        response.setHeader(HEADER_NAME, correlationId.toString());
        MDC.put(MDC_KEY, correlationId.toString());
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    public static UUID currentOrGenerate(HttpServletRequest request) {
        Object attr = request != null ? request.getAttribute(REQUEST_ATTR) : null;
        if (attr instanceof UUID uuid) {
            return uuid;
        }
        String mdc = MDC.get(MDC_KEY);
        return parseOrGenerate(mdc);
    }

    static UUID parseOrGenerate(String raw) {
        if (raw != null && !raw.isBlank()) {
            try {
                return UUID.fromString(raw.trim());
            } catch (IllegalArgumentException ignored) {
                // Mint fresh UUIDv4 if client sent malformed correlation header
            }
        }
        return UUID.randomUUID();
    }
}
