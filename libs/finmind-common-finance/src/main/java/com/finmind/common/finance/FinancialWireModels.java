package com.finmind.common.finance;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Shared non-domain financial response wire primitives aligned to common-components.v1.yaml
 * (BR-04, BR-05, BR-12, BR-15, AC-13).
 */
public final class FinancialWireModels {

    private FinancialWireModels() {}

    public enum DataAvailabilityStatus {
        AVAILABLE,
        PARTIAL,
        STALE,
        UNAVAILABLE,
        EMPTY
    }

    public enum DelayClass {
        REAL_TIME,
        DELAYED,
        END_OF_DAY,
        UNKNOWN,
        NOT_APPLICABLE
    }

    public enum ProviderGateStatus {
        GATED_PENDING_APPROVAL,
        ENABLED
    }

    public enum FxStatus {
        SINGLE_CURRENCY_NO_FX_NEEDED,
        CONVERTED,
        FX_UNAVAILABLE_PER_CURRENCY_ONLY
    }

    public record FreshnessMetadata(
            String source,
            DataAvailabilityStatus dataStatus,
            boolean isStale,
            Instant valuationAt,
            Instant retrievedAt,
            Instant staleSince,
            DelayClass delayClass,
            String providerMessage) {}

    public record FxRateInfo(
            String baseCurrency,
            String quoteCurrency,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal rate,
            String rateSource,
            Instant effectiveAt,
            Instant retrievedAt) {}

    public record FxConversionMetadata(
            FxStatus fxStatus,
            String reportingCurrency,
            List<FxRateInfo> fxRatesUsed,
            String disclosure) {}

    public record CalculationDisclosure(
            String formulaVersion,
            String formulaStatus,
            List<String> includedTypes,
            List<String> excludedTypes,
            String pendingRuleRef,
            boolean isPeriodComplete,
            String coverageDisclosure) {}
}
