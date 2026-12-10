package com.finmind.spike.indmoney;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Enforces BR-02, PORT-09, and MCP-03 read-only guardrails on provider scopes and tool names.
 */
public final class ReadOnlyMcpPolicy {

    private static final Set<String> ALLOWED_READ_SCOPES = Set.of("portfolio:read", "market:read");
    private static final Set<String> FORBIDDEN_TOOL_KEYWORDS = Set.of(
            "buy", "sell", "order", "trade", "redeem", "transfer", "withdraw", "execute", "write", "update", "delete", "create"
    );

    private ReadOnlyMcpPolicy() {}

    public static List<String> filterPermittedScopes(List<String> advertisedScopes) {
        if (advertisedScopes == null) {
            return List.of();
        }
        return advertisedScopes.stream()
                .filter(ALLOWED_READ_SCOPES::contains)
                .collect(Collectors.toList());
    }

    public static boolean isToolAllowedReadOnly(String toolName, Set<String> explicitAllowlist) {
        if (toolName == null || toolName.isBlank() || explicitAllowlist == null) {
            return false;
        }
        String normalized = toolName.toLowerCase();
        boolean hasForbiddenVerb = FORBIDDEN_TOOL_KEYWORDS.stream().anyMatch(normalized::contains);
        return !hasForbiddenVerb && explicitAllowlist.contains(toolName);
    }
}
