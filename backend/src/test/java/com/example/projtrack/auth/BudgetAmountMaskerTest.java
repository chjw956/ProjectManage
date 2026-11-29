package com.example.projtrack.auth;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class BudgetAmountMaskerTest {

    private static final BigDecimal PLANNED = new BigDecimal("10927000000");   // 10,927백만원
    private static final BigDecimal EXECUTED = new BigDecimal("3642333333");

    @Test
    @DisplayName("권한 있음 → 금액(백만원) + 집행률")
    void visible() {
        var v = BudgetAmountMasker.view(PLANNED, EXECUTED, true);

        assertThat(v.amountMasked()).isFalse();
        assertThat(v.plannedMillion()).isEqualByComparingTo("10927");
        assertThat(v.executedMillion()).isEqualByComparingTo("3642");
        assertThat(v.executionRate()).isEqualByComparingTo("33.3");
    }

    @Test
    @DisplayName("권한 없음 → 금액 null, amountMasked=true, 집행률은 원 금액 기준 같은 값")
    void masked() {
        var visible = BudgetAmountMasker.view(PLANNED, EXECUTED, true);
        var masked = BudgetAmountMasker.view(PLANNED, EXECUTED, false);

        assertThat(masked.amountMasked()).isTrue();
        assertThat(masked.plannedMillion()).isNull();
        assertThat(masked.executedMillion()).isNull();
        assertThat(masked.executionRate()).isEqualByComparingTo(visible.executionRate());
    }

    @Test
    @DisplayName("계획 총액 0 → 집행률 null (0으로 나누기 없음)")
    void zeroPlanned() {
        assertThat(BudgetAmountMasker.view(BigDecimal.ZERO, EXECUTED, true).executionRate()).isNull();
        assertThat(BudgetAmountMasker.view(BigDecimal.ZERO, EXECUTED, false).executionRate()).isNull();
    }

    @Test
    @DisplayName("계획 총액 null → 집행률 null, 금액 null")
    void nullPlanned() {
        var v = BudgetAmountMasker.view(null, null, true);
        assertThat(v.executionRate()).isNull();
        assertThat(v.plannedMillion()).isNull();
    }

    @Test
    @DisplayName("집행 null → 0으로 보고 집행률 0")
    void nullExecuted() {
        assertThat(BudgetAmountMasker.view(PLANNED, null, false).executionRate()).isEqualByComparingTo("0");
    }
}
