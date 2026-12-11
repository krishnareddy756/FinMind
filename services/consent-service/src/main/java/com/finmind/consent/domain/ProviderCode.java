package com.finmind.consent.domain;

import java.util.Locale;

/**
 * Supported external financial data providers (DEC-14 gated).
 */
public enum ProviderCode {
    INDMONEY_MCP("indmoney");

    private final String pathSlug;

    ProviderCode(String pathSlug) {
        this.pathSlug = pathSlug;
    }

    public String pathSlug() {
        return pathSlug;
    }

    public static ProviderCode fromPathSlug(String slug) {
        if (slug == null || slug.isBlank()) {
            return null;
        }
        String normalized = slug.trim().toLowerCase(Locale.ROOT);
        for (ProviderCode code : values()) {
            if (code.pathSlug.equals(normalized)) {
                return code;
            }
        }
        return null;
    }
}
