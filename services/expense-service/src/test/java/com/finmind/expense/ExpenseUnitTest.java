package com.finmind.expense;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finmind.common.web.FinMindApiException;
import com.finmind.expense.api.ExpenseDtos.ColumnMappingDto;
import com.finmind.expense.application.CsvDocumentParser;
import com.finmind.expense.application.CsvRowValidator;
import com.finmind.expense.domain.CategoryEntity;
import com.finmind.expense.domain.CategoryType;
import com.finmind.expense.domain.CsvSafetyUtil;
import com.finmind.expense.domain.DedupFingerprintCalculator;
import com.finmind.expense.domain.TransactionType;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class ExpenseUnitTest {

    private final CsvDocumentParser parser = new CsvDocumentParser();
    private final CsvRowValidator validator = new CsvRowValidator();

    private final List<CategoryEntity> sampleCategories = List.of(
            new CategoryEntity(
                    UUID.fromString("00000000-0000-4000-8000-000000000102"),
                    null,
                    "Food",
                    CategoryType.EXPENSE,
                    true,
                    Instant.EPOCH),
            new CategoryEntity(
                    UUID.fromString("00000000-0000-4000-8000-000000000108"),
                    null,
                    "Other",
                    CategoryType.EXPENSE,
                    true,
                    Instant.EPOCH),
            new CategoryEntity(
                    UUID.fromString("00000000-0000-4000-8000-000000000201"),
                    null,
                    "Salary",
                    CategoryType.INCOME,
                    true,
                    Instant.EPOCH),
            new CategoryEntity(
                    UUID.fromString("00000000-0000-4000-8000-000000000401"),
                    null,
                    "SIP / Investment",
                    CategoryType.INVESTMENT,
                    true,
                    Instant.EPOCH));

    @Test
    void csvParserHandlesUtf8BomQuotedCommasAndRejectsMalformedOrOversizedRows() {
        String csvWithBom = "\uFEFFDate,Amount,Merchant,Note\r\n"
                + "2026-11-15,\"1,250.50\",\"Swiggy, Bengaluru\",\"Dinner \"\"special\"\"\"\r\n";
        String decoded = parser.decodeStrictUtf8(csvWithBom.getBytes(StandardCharsets.UTF_8));
        CsvDocumentParser.ParsedCsvDocument doc = parser.parseText(decoded, 100);

        assertThat(doc.headers()).containsExactly("Date", "Amount", "Merchant", "Note");
        assertThat(doc.rows()).hasSize(1);
        assertThat(doc.rows().get(0))
                .containsEntry("Amount", "1,250.50")
                .containsEntry("Merchant", "Swiggy, Bengaluru")
                .containsEntry("Note", "Dinner \"special\"");

        assertThatThrownBy(() -> parser.decodeStrictUtf8(new byte[] {(byte) 0xFF, (byte) 0xFE}))
                .isInstanceOf(FinMindApiException.class);

        assertThatThrownBy(() -> parser.parseText("Date,Amount\n2026-11-01,\"unclosed", 10))
                .isInstanceOf(FinMindApiException.class)
                .extracting(ex -> ((FinMindApiException) ex).getErrorCode())
                .isEqualTo("INVALID_IMPORT_FILE");

        assertThatThrownBy(() -> parser.parseText("Date,Date\n2026-11-01,100", 10))
                .isInstanceOf(FinMindApiException.class);

        assertThatThrownBy(() -> parser.parseText("Date,Amount\n2026-11-01,10\n2026-11-02,20\n2026-11-03,30", 2))
                .isInstanceOf(FinMindApiException.class)
                .extracting(ex -> ((FinMindApiException) ex).getStatus())
                .isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
    }

    @Test
    void csvRowValidatorParsesAllFiveDec13TypesIndianFormatsAndReportsFieldErrors() {
        ColumnMappingDto mapping =
                new ColumnMappingDto("TxnDate", "Amt", "Type", "Cat", "Payee", "Memo", "Curr");

        var validSip = validator.validateRow(
                Map.of(
                        "TxnDate", "15/11/2026",
                        "Amt", "₹1,25,000.50",
                        "Type", "SIP",
                        "Cat", "",
                        "Payee", "Nifty 50 Index",
                        "Memo", "Monthly SIP",
                        "Curr", ""),
                mapping,
                "en-IN",
                "INR",
                null,
                sampleCategories);
        assertThat(validSip.isValid()).isTrue();
        assertThat(validSip.txType()).isEqualTo(TransactionType.INVESTMENT_CONTRIBUTION);
        assertThat(validSip.amount()).isEqualByComparingTo("125000.5000");
        assertThat(validSip.currency()).isEqualTo("INR");
        assertThat(validSip.transactionDate()).isEqualTo(LocalDate.of(2026, 11, 15));
        assertThat(validSip.categoryName()).isEqualTo("SIP / Investment");

        var invalidRow = validator.validateRow(
                Map.of(
                        "TxnDate", "not-a-date",
                        "Amt", "0.00",
                        "Type", "CRYPTO_BUY",
                        "Curr", "12"),
                mapping,
                "en-IN",
                "INR",
                null,
                sampleCategories);
        assertThat(invalidRow.isValid()).isFalse();
        assertThat(invalidRow.issues())
                .extracting(CsvRowValidator.ValidationIssue::fieldName)
                .contains("date", "amount", "txType", "currency");
    }

    @Test
    void csvSafetyNeutralizesFormulaInjectionAndSanitizesMaliciousFilenames() {
        assertThat(CsvSafetyUtil.safeCsvCell("=CMD|' /C calc'!A0")).isEqualTo("'=CMD|' /C calc'!A0");
        assertThat(CsvSafetyUtil.safeCsvCell("+SUM(A1:A2),\"evil\"")).isEqualTo("\"'"+ "+SUM(A1:A2),\"\"evil\"\"\"");
        assertThat(CsvSafetyUtil.safeCsvCell("-100")).isEqualTo("'-100");
        assertThat(CsvSafetyUtil.safeCsvCell("@IMPORTXML()")).isEqualTo("'@IMPORTXML()");
        assertThat(CsvSafetyUtil.sanitizeFilename("../../etc/passwd\u0000.csv")).isEqualTo("passwd_.csv");
    }

    @Test
    void dedupFingerprintNormalizesMerchantWhitespaceAndCaseDeterministically() {
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        String fp1 = DedupFingerprintCalculator.compute(
                userA, LocalDate.of(2026, 11, 10), new BigDecimal("450.00"), "inr", "  Blue   Tokai Coffee ");
        String fp2 = DedupFingerprintCalculator.compute(
                userA, LocalDate.of(2026, 11, 10), new BigDecimal("450.0000"), "INR", "blue tokai coffee");
        String fpOtherUser = DedupFingerprintCalculator.compute(
                userB, LocalDate.of(2026, 11, 10), new BigDecimal("450.0000"), "INR", "blue tokai coffee");

        assertThat(fp1).hasSize(64).isEqualTo(fp2);
        assertThat(fp1).isNotEqualTo(fpOtherUser);
    }

    @Test
    void budgetUtilizationUsesExactBigDecimalRoundingAndHandlesOverBudgetNegatives() {
        var budget = new com.finmind.expense.domain.BudgetEntity(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.fromString("00000000-0000-4000-8000-000000000102"),
                "2026-11",
                new BigDecimal("3000.0000"),
                "INR",
                false,
                null,
                Instant.EPOCH);

        var partial = com.finmind.expense.application.BudgetService.computeUtilization(
                budget, "Food", new BigDecimal("1000.0000"));
        assertThat(partial.limitAmount()).isEqualTo("3000.0000");
        assertThat(partial.spentAmount()).isEqualTo("1000.0000");
        assertThat(partial.remainingAmount()).isEqualTo("2000.0000");
        assertThat(partial.utilizationPct()).isEqualTo("33.3333");
        assertThat(partial.isOverBudget()).isFalse();

        var exceeded = com.finmind.expense.application.BudgetService.computeUtilization(
                budget, "Food", new BigDecimal("3450.7500"));
        assertThat(exceeded.remainingAmount()).isEqualTo("-450.7500");
        assertThat(exceeded.utilizationPct()).isEqualTo("115.0250");
        assertThat(exceeded.isOverBudget()).isTrue();
    }
}
