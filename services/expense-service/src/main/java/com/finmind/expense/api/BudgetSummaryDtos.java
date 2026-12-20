package com.finmind.expense.api;

import com.finmind.common.finance.FinancialWireModels.CalculationDisclosure;
import com.finmind.common.finance.FinancialWireModels.DataAvailabilityStatus;
import com.finmind.expense.api.ExpenseDtos.TransactionDto;
import com.finmind.expense.domain.TransactionType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class BudgetSummaryDtos {

    public static final String PERIOD_YM_REGEX = "^\\d{4}-(0[1-9]|1[0-2])$";

    private BudgetSummaryDtos() {}

    public record CreateBudgetRequest(
            UUID categoryId,
            @NotBlank @Pattern(regexp = PERIOD_YM_REGEX, message = "periodYm must match YYYY-MM")
                    String periodYm,
            @NotBlank @Pattern(
                            regexp = ExpenseDtos.POSITIVE_DECIMAL_REGEX,
                            message = "limitAmount must be a positive decimal with up to 4 decimal places")
                    String limitAmount,
            @Pattern(
                            regexp = ExpenseDtos.CURRENCY_REGEX,
                            message = "currency must be a 3-letter uppercase ISO 4217 code")
                    String currency,
            Boolean rolloverEnabled) {}

    public record UpdateBudgetRequest(
            @Pattern(
                            regexp = ExpenseDtos.POSITIVE_DECIMAL_REGEX,
                            message = "limitAmount must be a positive decimal with up to 4 decimal places")
                    String limitAmount,
            Boolean rolloverEnabled,
            @PositiveOrZero Long expectedVersion) {}

    public record BudgetDto(
            UUID id,
            UUID categoryId,
            String categoryName,
            String periodYm,
            String limitAmount,
            String currency,
            boolean rolloverEnabled,
            long version) {}

    public record BudgetListResponse(List<BudgetDto> items) {}

    public record BudgetUtilizationDto(
            UUID budgetId,
            UUID categoryId,
            String categoryName,
            String periodYm,
            String currency,
            String limitAmount,
            String spentAmount,
            String remainingAmount,
            String utilizationPct,
            boolean isOverBudget) {}

    public record BudgetStatusResponse(
            String periodYm,
            boolean isPeriodComplete,
            String coverageDisclosure,
            BudgetUtilizationDto overallBudget,
            List<BudgetUtilizationDto> categoryBudgets) {}

    public record CurrencySummaryBreakdown(
            String currency,
            String totalIncome,
            String totalExpenses,
            String totalRefunds,
            String totalTransfers,
            String totalInvestmentContributions,
            String netCashFlow,
            int transactionCount) {}

    public record ExpensePeriodSummaryResponse(
            DataAvailabilityStatus dataStatus,
            LocalDate periodStart,
            LocalDate periodEnd,
            boolean isPeriodComplete,
            String coverageDisclosure,
            List<CurrencySummaryBreakdown> currencyBreakdowns,
            CalculationDisclosure calculationDisclosure) {}

    public record CategoryBreakdownItem(
            UUID categoryId, String categoryName, String amount, String sharePct, int transactionCount) {}

    public record CurrencyBreakdownGroup(
            String currency, String totalAmount, List<CategoryBreakdownItem> categories) {}

    public record ExpenseBreakdownResponse(
            DataAvailabilityStatus dataStatus,
            LocalDate periodStart,
            LocalDate periodEnd,
            boolean isPeriodComplete,
            String coverageDisclosure,
            TransactionType txType,
            List<CurrencyBreakdownGroup> currencyGroups) {}

    public record InternalBoundedTransactionsResponse(List<TransactionDto> items, boolean truncated) {}
}
