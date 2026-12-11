package com.finmind.expense.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

/**
 * Deterministic SHA-256 deduplication fingerprint calculator (EXP-06, BR-08, OQ-31).
 * Fingerprint = SHA-256(userId | date | scaledAmount | currency | normalizedMerchant).
 */
public final class DedupFingerprintCalculator {

    private DedupFingerprintCalculator() {}

    public static String normalizeMerchant(String merchant) {
        if (merchant == null) {
            return "";
        }
        return merchant.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    public static String compute(
            UUID userId, LocalDate transactionDate, BigDecimal amount, String currency, String merchant) {
        String canonical = userId
                + "|"
                + transactionDate
                + "|"
                + amount.setScale(4, RoundingMode.HALF_UP).toPlainString()
                + "|"
                + currency.trim().toUpperCase(Locale.ROOT)
                + "|"
                + normalizeMerchant(merchant);
        return sha256Hex(canonical.getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
