package com.example.projtrack.gov;

import com.example.projtrack.gov.GovGrantCalculator.Line;
import com.example.projtrack.gov.GovGrantCalculator.Paid;
import com.example.projtrack.gov.GovGrantCalculator.Result;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 비목별 집행 (slice-budget.md §E). 비목 집행액은 저장하지 않고 연결된 집행 항목에서 계산한다 */
class GovGrantCalculatorTest {

    static BigDecimal w(long v) { return BigDecimal.valueOf(v); }

    @Test
    @DisplayName("비목 집행액 = 연결된 집행 항목의 집행금액 합, 잔액·집행률 계산")
    void lineExecuted() {
        Result r = GovGrantCalculator.compute(
            List.of(new Line(1L, w(150)), new Line(2L, w(80))),
            List.of(new Paid(1L, w(30), false), new Paid(1L, w(15), false), new Paid(2L, w(12), false)),
            w(200), w(30));

        assertThat(r.rows()).hasSize(2);
        assertThat(r.rows().get(0).executed()).isEqualByComparingTo(w(45));
        assertThat(r.rows().get(0).remaining()).isEqualByComparingTo(w(105));
        assertThat(r.rows().get(0).rate()).isEqualByComparingTo("30.0");
        assertThat(r.rows().get(0).paidCount()).isEqualTo(2);
        assertThat(r.budgetTotal()).isEqualByComparingTo(w(230));
        assertThat(r.executedTotal()).isEqualByComparingTo(w(57));
        assertThat(r.rate()).isEqualByComparingTo("24.8");
        assertThat(r.mismatch()).isFalse();
    }

    @Test
    @DisplayName("예정액(결재 전 법인카드): 잔액은 그대로, 예상 잔액 = 예산 − 집행 − 예정. 예상 잔액은 음수가 될 수 있고 없는 비목의 예정은 무시한다")
    void pendingAndExpectedRemaining() {
        Result r = GovGrantCalculator.compute(
            List.of(new Line(1L, w(100)), new Line(2L, w(50))),
            List.of(new Paid(1L, w(30), false)),
            java.util.Map.of(1L, w(20), 2L, w(60), 99L, w(7)),
            null, null);

        assertThat(r.rows().get(0).remaining()).isEqualByComparingTo(w(70));
        assertThat(r.rows().get(0).pending()).isEqualByComparingTo(w(20));
        assertThat(r.rows().get(0).expectedRemaining()).isEqualByComparingTo(w(50));
        assertThat(r.rows().get(1).expectedRemaining()).isEqualByComparingTo(w(-10));
        assertThat(r.pendingTotal()).isEqualByComparingTo(w(80));
        assertThat(r.expectedRemainingTotal()).isEqualByComparingTo(w(40));
    }

    @Test
    @DisplayName("예정액이 없으면 예상 잔액 = 잔액")
    void noPending() {
        Result r = GovGrantCalculator.compute(List.of(new Line(1L, w(100))), List.of(new Paid(1L, w(30), false)), null, null);
        assertThat(r.rows().get(0).pending()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(r.rows().get(0).expectedRemaining()).isEqualByComparingTo(w(70));
        assertThat(r.expectedRemainingTotal()).isEqualByComparingTo(r.remainingTotal());
    }

    @Test
    @DisplayName("입력이 불완전한 집행 항목은 비목 집행액에서 빠진다 (예산 화면 합계와 같은 규칙)")
    void incompleteExcluded() {
        Result r = GovGrantCalculator.compute(List.of(new Line(1L, w(100))),
            List.of(new Paid(1L, w(30), true), new Paid(1L, w(10), false)), null, null);

        assertThat(r.rows().get(0).executed()).isEqualByComparingTo(w(10));
        assertThat(r.rows().get(0).paidCount()).isEqualTo(1);
        assertThat(r.excludedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("비목이 없거나 다른 사업 비목을 가리키는 집행은 미연결로 센다")
    void unlinked() {
        Result r = GovGrantCalculator.compute(List.of(new Line(1L, w(100))),
            List.of(new Paid(null, w(5), false), new Paid(99L, w(5), false), new Paid(null, w(5), true)), null, null);

        assertThat(r.unlinkedCount()).isEqualTo(3);
        assertThat(r.rows().get(0).executed()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("초과 집행 → 잔액 음수, 예산 0 → 집행률 null")
    void overspendAndZeroBudget() {
        Result r = GovGrantCalculator.compute(List.of(new Line(1L, w(10)), new Line(2L, w(0))),
            List.of(new Paid(1L, w(12), false), new Paid(2L, w(3), false)), null, null);

        assertThat(r.rows().get(0).remaining()).isEqualByComparingTo(w(-2));
        assertThat(r.rows().get(0).rate()).isEqualByComparingTo("120.0");
        assertThat(r.rows().get(1).rate()).isNull();
    }

    @Test
    @DisplayName("비목 합계 ≠ 정부출연금 + 기업부담금 → 불일치. 협약 금액이 모두 미정이면 비교하지 않는다")
    void mismatch() {
        List<Line> lines = List.of(new Line(1L, w(150)), new Line(2L, w(80)));
        assertThat(GovGrantCalculator.compute(lines, List.of(), w(300), w(100)).mismatch()).isTrue();
        assertThat(GovGrantCalculator.compute(lines, List.of(), w(230), null).mismatch()).isFalse();
        assertThat(GovGrantCalculator.compute(lines, List.of(), null, null).mismatch()).isFalse();
    }

    @Test
    @DisplayName("비목이 없으면 합계 0, 집행률 null")
    void noLines() {
        Result r = GovGrantCalculator.compute(List.of(), List.of(new Paid(null, w(5), false)), w(10), w(0));

        assertThat(r.rows()).isEmpty();
        assertThat(r.budgetTotal()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(r.rate()).isNull();
        assertThat(r.unlinkedCount()).isEqualTo(1);
        assertThat(r.mismatch()).isTrue();
    }
}
