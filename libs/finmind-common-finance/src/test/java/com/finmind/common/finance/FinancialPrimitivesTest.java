package com.finmind.common.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class FinancialPrimitivesTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void moneyNormalizesScaleAndSerializesAsExactString() {
        Money money = Money.inr(new BigDecimal("125430.5"));
        assertThat(money.amount()).isEqualByComparingTo("125430.5000");
        assertThat(money.amount().scale()).isEqualTo(4);
        assertThat(money.currency()).isEqualTo("INR");

        String json = jsonMapper.writeValueAsString(money);
        assertThat(json).contains("\"amount\":\"125430.5000\"");
        assertThat(json).contains("\"currency\":\"INR\"");
    }

    @Test
    void moneyRejectsMixedCurrencyAdditionWithoutFx() {
        Money inr = Money.of(new BigDecimal("100.00"), "INR");
        Money usd = Money.of(new BigDecimal("10.00"), "USD");
        assertThatThrownBy(() -> inr.add(usd))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("BR-15");
    }

    @Test
    void moneyRejectsInvalidIsoCurrency() {
        assertThatThrownBy(() -> Money.of(BigDecimal.TEN, "inr"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void periodYmComputesCalendarBoundsAndCompleteness() {
        PeriodYm nov = new PeriodYm("2026-11");
        assertThat(nov.startDate()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(nov.endDate()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(nov.isCompleteAsOf(LocalDate.of(2026, 12, 1))).isTrue();
        assertThat(nov.isCompleteAsOf(LocalDate.of(2026, 11, 15))).isFalse();
    }
}
