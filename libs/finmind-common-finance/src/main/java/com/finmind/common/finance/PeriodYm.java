package com.finmind.common.finance;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Normalized monthly period key (YYYY-MM) with LocalDate boundary helpers (ADR-012, DMD-003).
 */
public record PeriodYm(String value) {

    private static final Pattern PATTERN = Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])$");

    public PeriodYm {
        Objects.requireNonNull(value, "periodYm must not be null");
        if (!PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException("PeriodYm must match YYYY-MM: " + value);
        }
    }

    public static PeriodYm of(YearMonth yearMonth) {
        Objects.requireNonNull(yearMonth, "yearMonth must not be null");
        return new PeriodYm(yearMonth.toString());
    }

    public YearMonth toYearMonth() {
        return YearMonth.parse(value);
    }

    public LocalDate startDate() {
        return toYearMonth().atDay(1);
    }

    public LocalDate endDate() {
        return toYearMonth().atEndOfMonth();
    }

    public boolean isCompleteAsOf(LocalDate referenceDate) {
        Objects.requireNonNull(referenceDate, "referenceDate must not be null");
        return referenceDate.isAfter(endDate());
    }
}
