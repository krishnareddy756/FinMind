package com.finmind.expense.domain;

/**
 * Security utilities for CSV export neutralization (OWASP formula-injection defense) and safe filename sanitization.
 */
public final class CsvSafetyUtil {

    private CsvSafetyUtil() {}

    /**
     * Escapes a cell per RFC 4180 and neutralizes leading spreadsheet formula triggers (=, +, -, @, tab, CR).
     */
    public static String safeCsvCell(String value) {
        if (value == null) {
            return "";
        }
        String sanitized = value;
        if (!sanitized.isEmpty()) {
            char first = sanitized.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                sanitized = "'" + sanitized;
            }
        }
        boolean needsQuoting = sanitized.contains(",")
                || sanitized.contains("\"")
                || sanitized.contains("\n")
                || sanitized.contains("\r");
        if (needsQuoting) {
            return "\"" + sanitized.replace("\"", "\"\"") + "\"";
        }
        return sanitized;
    }

    /**
     * Strips path traversal segments, null bytes, and control characters from uploaded filenames.
     */
    public static String sanitizeFilename(String rawFilename) {
        if (rawFilename == null || rawFilename.isBlank()) {
            return "upload.csv";
        }
        String cleaned = rawFilename.replace('\0', '_').replace('\\', '/');
        int lastSlash = cleaned.lastIndexOf('/');
        if (lastSlash >= 0) {
            cleaned = cleaned.substring(lastSlash + 1);
        }
        cleaned = cleaned.replaceAll("[\\p{Cntrl}]", "").trim();
        cleaned = cleaned.replace("..", "_");
        if (cleaned.isBlank()) {
            return "upload.csv";
        }
        return cleaned.length() > 255 ? cleaned.substring(0, 255) : cleaned;
    }
}
