package com.finmind.spike.gemini;

import java.util.List;

/**
 * Structured response schema used to test Spring AI BeanOutputConverter
 * alignment with BRD section 7.4 (facts, calculations, sources, currency, freshness).
 */
public record FinancialAnswer(
        String summary,
        String currency,
        String reportingPeriod,
        String dataFreshness,
        boolean partialData,
        List<CalculationFact> calculations,
        List<String> caveats
) {
    public record CalculationFact(
            String metric,
            String value,
            String sourceTool
    ) {}
}
