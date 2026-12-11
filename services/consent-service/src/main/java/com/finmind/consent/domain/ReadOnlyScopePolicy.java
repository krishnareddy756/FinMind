package com.finmind.consent.domain;

import com.finmind.common.web.FinMindApiException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.http.HttpStatus;

/**
 * Enforces strict read-only external provider scope allowlisting (BR-02, MCP-03, Spike 2).
 * Any write, trade, order, or insights:write scope is unconditionally rejected with 403 SCOPE_VIOLATION_WRITE_FORBIDDEN.
 */
public final class ReadOnlyScopePolicy {

    public static final Set<String> ALLOWLISTED_READ_ONLY_SCOPES = Set.of("portfolio:read", "market:read");

    private ReadOnlyScopePolicy() {}

    public static List<String> validateAndNormalize(List<String> requestedScopes) {
        if (requestedScopes == null || requestedScopes.isEmpty()) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "At least one allowlisted read-only scope is required.",
                    false);
        }

        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String rawScope : requestedScopes) {
            if (rawScope == null || rawScope.isBlank()) {
                throw new FinMindApiException(
                        HttpStatus.BAD_REQUEST,
                        "VALIDATION_ERROR",
                        "Requested scopes must not contain blank values.",
                        false);
            }
            String scope = rawScope.trim().toLowerCase(Locale.ROOT);
            if (isForbiddenWriteScope(scope)) {
                throw new FinMindApiException(
                        HttpStatus.FORBIDDEN,
                        "SCOPE_VIOLATION_WRITE_FORBIDDEN",
                        "Write, trade, or non-read-only scope '" + scope + "' is strictly prohibited.",
                        false);
            }
            if (!ALLOWLISTED_READ_ONLY_SCOPES.contains(scope)) {
                throw new FinMindApiException(
                        HttpStatus.BAD_REQUEST,
                        "VALIDATION_ERROR",
                        "Unsupported scope '" + scope + "'. Allowed read-only scopes: portfolio:read, market:read.",
                        false);
            }
            normalized.add(scope);
        }
        return new ArrayList<>(normalized);
    }

    private static boolean isForbiddenWriteScope(String scope) {
        return scope.equals("insights:write")
                || scope.contains("write")
                || scope.contains("trade")
                || scope.contains("order")
                || scope.contains("execute")
                || scope.contains("transfer");
    }
}
