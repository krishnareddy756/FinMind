package com.finmind.expense.application;

import com.finmind.common.finance.Money;
import com.finmind.expense.api.ExpenseDtos.ColumnMappingDto;
import com.finmind.expense.domain.CategoryEntity;
import com.finmind.expense.domain.CategoryType;
import com.finmind.expense.domain.TransactionType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Pure per-row parser and validator for staged CSV import records (EXP-04, A-IMP-02..04, DEC-13).
 */
@Component
public class CsvRowValidator {

    private static final Pattern ISO_CURRENCY = Pattern.compile("^[A-Z]{3}$");
    private static final List<DateTimeFormatter> IN_DATE_FORMATS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            DateTimeFormatter.ofPattern("dd-MM-yyyy"),
            DateTimeFormatter.ofPattern("d/M/yyyy"));
    private static final List<DateTimeFormatter> US_DATE_FORMATS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("MM/dd/yyyy"),
            DateTimeFormatter.ofPattern("MM-dd-yyyy"),
            DateTimeFormatter.ofPattern("M/d/yyyy"));

    public record ValidationIssue(String fieldName, String errorCode, String errorMessage) {}

    public record ParsedRowResult(
            TransactionType txType,
            BigDecimal amount,
            String currency,
            LocalDate transactionDate,
            UUID categoryId,
            String categoryName,
            String merchant,
            String note,
            List<ValidationIssue> issues) {
        public boolean isValid() {
            return issues.isEmpty();
        }
    }

    public ParsedRowResult validateRow(
            Map<String, String> rawRow,
            ColumnMappingDto mapping,
            String localeUsed,
            String defaultCurrency,
            String explicitDateFormat,
            List<CategoryEntity> visibleCategories) {
        List<ValidationIssue> issues = new ArrayList<>();

        LocalDate parsedDate = parseDate(
                readCell(rawRow, mapping.dateColumn()), localeUsed, explicitDateFormat, issues);

        ParsedAmountAndHint amountHint = parseAmount(readCell(rawRow, mapping.amountColumn()), issues);
        TransactionType txType = parseTransactionType(
                readCell(rawRow, mapping.txTypeColumn()), amountHint.negativeSign(), issues);
        String currency = parseCurrency(readCell(rawRow, mapping.currencyColumn()), defaultCurrency, issues);

        String merchant = trimAndCap(readCell(rawRow, mapping.merchantColumn()), 160, "merchant", issues);
        String note = trimAndCap(readCell(rawRow, mapping.noteColumn()), 500, "note", issues);

        String rawCategory = readCell(rawRow, mapping.categoryColumn());
        CategoryEntity resolvedCategory = resolveCategory(rawCategory, txType, visibleCategories);
        UUID categoryId = resolvedCategory != null ? resolvedCategory.getId() : null;
        String categoryName = resolvedCategory != null ? resolvedCategory.getName() : null;
        if (categoryId == null && issues.isEmpty()) {
            issues.add(new ValidationIssue(
                    "category", "CATEGORY_UNRESOLVED", "No default category available for this transaction type."));
        }

        return new ParsedRowResult(
                txType,
                amountHint.positiveAmount(),
                currency,
                parsedDate,
                categoryId,
                categoryName,
                merchant,
                note,
                issues);
    }

    private static String readCell(Map<String, String> row, String columnName) {
        if (columnName == null || columnName.isBlank()) {
            return null;
        }
        String val = row.get(columnName);
        return val == null ? null : val.trim();
    }

    private static LocalDate parseDate(
            String raw, String localeUsed, String explicitDateFormat, List<ValidationIssue> issues) {
        if (raw == null || raw.isBlank()) {
            issues.add(new ValidationIssue("date", "REQUIRED_FIELD", "Transaction date is required."));
            return null;
        }
        if (explicitDateFormat != null && !explicitDateFormat.isBlank()) {
            try {
                return LocalDate.parse(raw, DateTimeFormatter.ofPattern(explicitDateFormat.trim()));
            } catch (Exception ex) {
                issues.add(new ValidationIssue(
                        "date",
                        "INVALID_DATE",
                        "Date '" + raw + "' does not match format '" + explicitDateFormat + "'."));
                return null;
            }
        }
        List<DateTimeFormatter> candidates =
                "en-US".equalsIgnoreCase(localeUsed) ? US_DATE_FORMATS : IN_DATE_FORMATS;
        for (DateTimeFormatter fmt : candidates) {
            try {
                return LocalDate.parse(raw, fmt);
            } catch (DateTimeParseException ignored) {
                // try next candidate format
            }
        }
        issues.add(new ValidationIssue(
                "date", "INVALID_DATE", "Unrecognized date '" + raw + "'. Use YYYY-MM-DD or DD/MM/YYYY."));
        return null;
    }

    private record ParsedAmountAndHint(BigDecimal positiveAmount, boolean negativeSign) {}

    private static ParsedAmountAndHint parseAmount(String raw, List<ValidationIssue> issues) {
        if (raw == null || raw.isBlank()) {
            issues.add(new ValidationIssue("amount", "REQUIRED_FIELD", "Amount is required."));
            return new ParsedAmountAndHint(null, false);
        }
        String cleaned = raw.replace("₹", "")
                .replace("$", "")
                .replace("€", "")
                .replace("£", "")
                .replace(",", "")
                .replace(" ", "")
                .trim();
        boolean accountingNeg = cleaned.startsWith("(") && cleaned.endsWith(")");
        if (accountingNeg) {
            cleaned = "-" + cleaned.substring(1, cleaned.length() - 1);
        }
        try {
            BigDecimal value = new BigDecimal(cleaned);
            if (value.compareTo(BigDecimal.ZERO) == 0) {
                issues.add(new ValidationIssue("amount", "AMOUNT_ZERO", "Amount must be strictly greater than zero."));
                return new ParsedAmountAndHint(null, false);
            }
            boolean negative = value.compareTo(BigDecimal.ZERO) < 0;
            BigDecimal positive = value.abs().setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP);
            if (positive.precision() - positive.scale() > 15) {
                issues.add(new ValidationIssue("amount", "AMOUNT_OUT_OF_RANGE", "Amount exceeds maximum precision."));
                return new ParsedAmountAndHint(null, negative);
            }
            return new ParsedAmountAndHint(positive, negative);
        } catch (NumberFormatException ex) {
            issues.add(new ValidationIssue("amount", "INVALID_AMOUNT", "Invalid numeric amount '" + raw + "'."));
            return new ParsedAmountAndHint(null, false);
        }
    }

    private static TransactionType parseTransactionType(
            String raw, boolean negativeAmountHint, List<ValidationIssue> issues) {
        if (raw == null || raw.isBlank()) {
            return negativeAmountHint ? TransactionType.EXPENSE : TransactionType.EXPENSE;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        return switch (upper) {
            case "EXPENSE", "DEBIT", "DR", "OUTFLOW", "PURCHASE" -> TransactionType.EXPENSE;
            case "INCOME", "CREDIT", "CR", "INFLOW", "SALARY" -> TransactionType.INCOME;
            case "TRANSFER", "INTERNAL_TRANSFER" -> TransactionType.TRANSFER;
            case "REFUND", "REVERSAL", "CASHBACK" -> TransactionType.REFUND;
            case "INVESTMENT_CONTRIBUTION", "INVESTMENT", "SIP" -> TransactionType.INVESTMENT_CONTRIBUTION;
            default -> {
                issues.add(new ValidationIssue(
                        "txType",
                        "INVALID_TX_TYPE",
                        "Unsupported transaction type '" + raw
                                + "'. Allowed: INCOME, EXPENSE, TRANSFER, REFUND, INVESTMENT_CONTRIBUTION."));
                yield null;
            }
        };
    }

    private static String parseCurrency(String raw, String defaultCurrency, List<ValidationIssue> issues) {
        if (raw == null || raw.isBlank()) {
            return defaultCurrency;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if (!ISO_CURRENCY.matcher(upper).matches()) {
            issues.add(new ValidationIssue(
                    "currency", "UNSUPPORTED_CURRENCY", "Invalid ISO 4217 currency code '" + raw + "'."));
            return null;
        }
        return upper;
    }

    private static String trimAndCap(String raw, int maxLen, String fieldName, List<ValidationIssue> issues) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > maxLen) {
            issues.add(new ValidationIssue(
                    fieldName,
                    "FIELD_TOO_LONG",
                    fieldName + " exceeds maximum length of " + maxLen + " characters."));
            return trimmed.substring(0, maxLen);
        }
        return trimmed;
    }

    private static CategoryEntity resolveCategory(
            String rawCategory, TransactionType txType, List<CategoryEntity> visibleCategories) {
        if (rawCategory != null && !rawCategory.isBlank()) {
            String target = rawCategory.trim().toLowerCase(Locale.ROOT);
            for (CategoryEntity cat : visibleCategories) {
                if (cat.isActive() && cat.getName().trim().toLowerCase(Locale.ROOT).equals(target)) {
                    return cat;
                }
            }
        }
        CategoryType fallbackType = mapDefaultCategoryType(txType);
        CategoryEntity fallbackByName = null;
        for (CategoryEntity cat : visibleCategories) {
            if (!cat.isActive()) {
                continue;
            }
            if (cat.getCategoryType() == fallbackType) {
                if ("Other".equalsIgnoreCase(cat.getName())
                        || "Other Income".equalsIgnoreCase(cat.getName())
                        || fallbackByName == null) {
                    fallbackByName = cat;
                }
            }
        }
        if (fallbackByName != null) {
            return fallbackByName;
        }
        return visibleCategories.stream().filter(CategoryEntity::isActive).findFirst().orElse(null);
    }

    private static CategoryType mapDefaultCategoryType(TransactionType txType) {
        if (txType == null) {
            return CategoryType.EXPENSE;
        }
        return switch (txType) {
            case INCOME -> CategoryType.INCOME;
            case TRANSFER -> CategoryType.TRANSFER;
            case INVESTMENT_CONTRIBUTION -> CategoryType.INVESTMENT;
            case EXPENSE, REFUND -> CategoryType.EXPENSE;
        };
    }
}
