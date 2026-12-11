package com.finmind.common.security;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Deterministic secret and token redactor for structured logs and error telemetry (A-SEC-10, A-OBS-06, AC-15).
 */
public final class SecretRedactor {

    private static final String REDACTED = "[REDACTED]";

    private static final List<Pattern> SECRET_PATTERNS = List.of(
            Pattern.compile("(?i)(Bearer\\s+)[A-Za-z0-9._~+/=-]+"),
            Pattern.compile("AIza[0-9A-Za-z_-]{20,}"),
            Pattern.compile("\\$argon2(?:id|i|d)\\$v=\\d+\\$m=\\d+,t=\\d+,p=\\d+\\$[^\"\\s,}]+"),
            Pattern.compile("(?i)(\"?(?:password|passwordHash|accessToken|access_token|refreshToken|refresh_token|apiKey|api_key|gemini_api_key|client_secret|clientSecret|authorization)\"?\\s*[:=]\\s*\"?)([^\"\\s,}]+)"),
            Pattern.compile("eyJ[A-Za-z0-9_-]{10,}\\.eyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}"));

    private SecretRedactor() {}

    public static String redact(String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        String result = input;
        result = SECRET_PATTERNS.get(0).matcher(result).replaceAll("$1" + REDACTED);
        result = SECRET_PATTERNS.get(1).matcher(result).replaceAll(REDACTED);
        result = SECRET_PATTERNS.get(2).matcher(result).replaceAll(REDACTED);
        result = SECRET_PATTERNS.get(3).matcher(result).replaceAll("$1" + REDACTED);
        result = SECRET_PATTERNS.get(4).matcher(result).replaceAll(REDACTED);
        return result;
    }
}
