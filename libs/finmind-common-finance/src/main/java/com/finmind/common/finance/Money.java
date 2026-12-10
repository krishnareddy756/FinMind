package com.finmind.common.finance;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Exact fixed-precision monetary value paired with an explicit ISO 4217 uppercase currency code.
 * Never uses binary floating-point types (A-DQ-02, BR-15, DMD-002).
 */
public record Money(
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount,
        String currency) {

    public static final int MONETARY_SCALE = 4;
    public static final String DEFAULT_CURRENCY = "INR";
    private static final Pattern ISO_4217 = Pattern.compile("^[A-Z]{3}$");

    public Money {
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(currency, "currency must not be null");
        if (!ISO_4217.matcher(currency).matches()) {
            throw new IllegalArgumentException("Currency must be a 3-letter uppercase ISO 4217 code: " + currency);
        }
        amount = amount.setScale(MONETARY_SCALE, RoundingMode.HALF_UP);
    }

    public static Money of(BigDecimal amount, String currency) {
        return new Money(amount, currency);
    }

    public static Money inr(BigDecimal amount) {
        return new Money(amount, DEFAULT_CURRENCY);
    }

    public static Money zero(String currency) {
        return new Money(BigDecimal.ZERO, currency);
    }

    public boolean isPositive() {
        return amount.compareTo(BigDecimal.ZERO) > 0;
    }

    public Money add(Money other) {
        Objects.requireNonNull(other, "other must not be null");
        if (!currency.equals(other.currency)) {
            throw new IllegalArgumentException(
                    "Cannot add Money in different currencies without sourced FX conversion (BR-15): "
                            + currency + " vs " + other.currency);
        }
        return new Money(amount.add(other.amount), currency);
    }
}
