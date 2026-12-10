package com.finmind.spike.isolation.shared;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Shared DTOs between expense-spike-svc and ai-spike-svc over synchronous REST (DEC-03).
 * Implements DEC-12 (explicit INR currency) and DEC-13 (five separate transaction types).
 */
public final class ExpenseContracts {

    private ExpenseContracts() {}

    public enum TransactionType {
        INCOME,
        EXPENSE,
        TRANSFER,
        REFUND,
        INVESTMENT_CONTRIBUTION
    }

    public record TransactionView(
            String id,
            String period,
            TransactionType type,
            String category,
            BigDecimal amount,
            String currency,
            String merchant
    ) {}

    public record PeriodSpendingSummary(
            String period,
            String currency,
            int transactionCount,
            BigDecimal totalIncome,
            BigDecimal totalExpenses,
            BigDecimal totalRefunds,
            BigDecimal totalTransfers,
            BigDecimal totalInvestmentContributions,
            BigDecimal netExpenseAfterRefunds,
            BigDecimal netCashFlow,
            Map<String, BigDecimal> expenseByCategory,
            String calculationBasis
    ) {}
}
