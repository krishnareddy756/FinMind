package com.finmind.spike.gemini;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * Deterministic backend calculation tools used solely for M0 Spike 1 verification
 * of BR-09 (no LLM arithmetic) and DEC-12/DEC-13 (INR + separate transaction types).
 */
@Component
public class DeterministicFinanceTools {

    public record SavingsRateResult(
            String currency,
            String period,
            BigDecimal totalIncome,
            BigDecimal totalExpenses,
            BigDecimal netSavings,
            BigDecimal savingsRatePercent,
            String formulaNote
    ) {}

    @Tool(description = "Deterministically calculates net savings and savings rate percentage in INR from income and expenses. Never compute these numbers mentally.")
    public SavingsRateResult calculateSavingsRate(
            @ToolParam(description = "Reporting period label, e.g. 2026-11") String period,
            @ToolParam(description = "Total income amount in INR") BigDecimal totalIncome,
            @ToolParam(description = "Total expense amount in INR (excluding transfers and investment contributions)") BigDecimal totalExpenses
    ) {
        if (totalIncome == null || totalExpenses == null) {
            throw new IllegalArgumentException("totalIncome and totalExpenses are required");
        }
        BigDecimal netSavings = totalIncome.subtract(totalExpenses).setScale(2, RoundingMode.HALF_UP);
        BigDecimal ratePercent = totalIncome.compareTo(BigDecimal.ZERO) > 0
                ? netSavings.multiply(BigDecimal.valueOf(100))
                        .divide(totalIncome, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        return new SavingsRateResult(
                "INR",
                period,
                totalIncome.setScale(2, RoundingMode.HALF_UP),
                totalExpenses.setScale(2, RoundingMode.HALF_UP),
                netSavings,
                ratePercent,
                "savings = income - expenses; transfers and investment_contributions excluded"
        );
    }
}
