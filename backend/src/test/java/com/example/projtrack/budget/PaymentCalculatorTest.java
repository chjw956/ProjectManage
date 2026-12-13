package com.example.projtrack.budget;

import com.example.projtrack.budget.PaymentCalculator.Item;
import com.example.projtrack.budget.PaymentCalculator.MonthRow;
import com.example.projtrack.budget.PaymentCalculator.Status;
import com.example.projtrack.budget.PaymentCalculator.Summary;
import com.example.projtrack.budget.PaymentCalculator.Timing;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 예산 집행 계산 (calc-rules §4·§5, slice-budget.md §B). DB 없음. */
class PaymentCalculatorTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 13);

    static BigDecimal won(long v) { return BigDecimal.valueOf(v); }

    /** 완전한 항목: 계획일·계획금액·주체 있음, 입력 확인 아님 */
    static Item planned(String planned, long amount) {
        return new Item(LocalDate.parse(planned), won(amount), null, null, "OWN", false);
    }

    static Item paid(String planned, long plannedAmount, String actual, long actualAmount) {
        return new Item(LocalDate.parse(planned), won(plannedAmount), LocalDate.parse(actual), won(actualAmount), "OWN", false);
    }

    @Nested
    @DisplayName("상태 (예정·집행·지연)")
    class StatusRule {

        @Test
        @DisplayName("오늘 = 계획일 → 지연 아님(예정), 다음 날 → 지연")
        void delayBoundary() {
            assertThat(PaymentCalculator.status(TODAY, null, TODAY)).isEqualTo(Status.PLANNED);
            assertThat(PaymentCalculator.status(TODAY.minusDays(1), null, TODAY)).isEqualTo(Status.DELAYED);
        }

        @Test
        @DisplayName("실집행일이 있으면 계획일이 지났어도 집행")
        void paidWins() {
            assertThat(PaymentCalculator.status(TODAY.minusDays(30), TODAY.minusDays(1), TODAY)).isEqualTo(Status.PAID);
        }

        @Test
        @DisplayName("계획일 미정이고 미집행 → 예정")
        void noPlannedDate() {
            assertThat(PaymentCalculator.status(null, null, TODAY)).isEqualTo(Status.PLANNED);
        }
    }

    @Nested
    @DisplayName("집행 시기 분류 (calc-rules §4)")
    class TimingRule {

        final LocalDate base = LocalDate.of(2027, 3, 1);

        @Test
        @DisplayName("기준일 미정 → 미분류")
        void noBaseDate() {
            assertThat(PaymentCalculator.timing(LocalDate.of(2026, 1, 1), null, null)).isEqualTo(Timing.UNCLASSIFIED);
        }

        @Test
        @DisplayName("비교일 = 기준일 → 설립 후, 하루 전 → 설립 전")
        void boundary() {
            assertThat(PaymentCalculator.timing(base, null, base)).isEqualTo(Timing.AFTER);
            assertThat(PaymentCalculator.timing(base.minusDays(1), null, base)).isEqualTo(Timing.BEFORE);
        }

        @Test
        @DisplayName("실집행일이 있으면 계획일 대신 실집행일로 비교")
        void actualDateFirst() {
            assertThat(PaymentCalculator.timing(base.plusDays(10), base.minusDays(1), base)).isEqualTo(Timing.BEFORE);
            assertThat(PaymentCalculator.timing(base.minusDays(10), base, base)).isEqualTo(Timing.AFTER);
        }

        @Test
        @DisplayName("계획일·실집행일 모두 없음 → 미분류")
        void noComparableDate() {
            assertThat(PaymentCalculator.timing(null, null, base)).isEqualTo(Timing.UNCLASSIFIED);
        }
    }

    @Nested
    @DisplayName("요약 (합계·집행률·지연·입력 점검)")
    class SummaryRule {

        @Test
        @DisplayName("계획금액 미정·주체 미지정·입력 확인 항목은 합계에서 빠지고 종류별 건수에 잡힌다")
        void incompleteExcluded() {
            var items = List.of(
                paid("2026-11-01", 100, "2026-11-02", 80),
                new Item(LocalDate.of(2026, 11, 5), null, null, null, "OWN", false),           // 계획금액 미정
                new Item(LocalDate.of(2026, 11, 6), won(50), null, null, null, false),          // 주체 미지정
                new Item(LocalDate.of(2026, 11, 7), won(70), LocalDate.of(2026, 11, 8), won(70), "JOINT", true) // 입력 확인
            );

            Summary s = PaymentCalculator.summarize(items, TODAY);

            assertThat(s.plannedTotal()).isEqualByComparingTo(won(100));
            assertThat(s.executedTotal()).isEqualByComparingTo(won(80));
            assertThat(s.plannedAmountMissing()).isEqualTo(1);
            assertThat(s.executorMissing()).isEqualTo(1);
            assertThat(s.needsCheck()).isEqualTo(1);
            assertThat(s.incompleteCount()).isEqualTo(3);
        }

        @Test
        @DisplayName("한 항목이 여러 문제를 가지면 종류별로 각각 세고, 불완전 건수는 1건")
        void multipleProblemsOneItem() {
            var items = List.of(new Item(LocalDate.of(2026, 11, 5), null, null, null, null, true));

            Summary s = PaymentCalculator.summarize(items, TODAY);

            assertThat(List.of(s.plannedAmountMissing(), s.executorMissing(), s.needsCheck())).containsExactly(1, 1, 1);
            assertThat(s.incompleteCount()).isEqualTo(1);
        }

        @Test
        @DisplayName("지연 건수는 입력이 불완전해도 센다 (금액이 아니라 일정 문제)")
        void delayedCountsAll() {
            var items = List.of(
                planned("2026-12-01", 10),
                new Item(LocalDate.of(2026, 12, 2), null, null, null, null, false),
                planned("2026-12-13", 10),     // 오늘 = 계획일 → 지연 아님
                paid("2026-12-01", 10, "2026-12-10", 10)
            );

            assertThat(PaymentCalculator.summarize(items, TODAY).delayed()).isEqualTo(2);
        }

        @Test
        @DisplayName("항목이 없으면 합계 0, 지연 0")
        void empty() {
            Summary s = PaymentCalculator.summarize(List.of(), TODAY);
            assertThat(s.plannedTotal()).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(s.executedTotal()).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(s.delayed()).isZero();
        }
    }

    @Nested
    @DisplayName("집행률")
    class RateRule {

        @Test
        @DisplayName("계획 총액 0 또는 null → 집행률 null (0으로 나누기 없음)")
        void zeroPlanned() {
            assertThat(PaymentCalculator.rate(BigDecimal.ZERO, won(10))).isNull();
            assertThat(PaymentCalculator.rate(null, won(10))).isNull();
        }

        @Test
        @DisplayName("집행 ÷ 계획, % 소수 1자리 반올림. 초과 집행은 100%를 넘는다")
        void ratio() {
            assertThat(PaymentCalculator.rate(won(300), won(100))).isEqualByComparingTo("33.3");
            assertThat(PaymentCalculator.rate(won(100), won(150))).isEqualByComparingTo("150.0");
            assertThat(PaymentCalculator.rate(won(100), null)).isEqualByComparingTo("0.0");
        }
    }

    @Nested
    @DisplayName("월별 소계·누계")
    class MonthlyRule {

        @Test
        @DisplayName("계획은 계획일의 월, 집행은 실집행일의 월에 집계. 계획만 있는 달, 둘 다 없는 중간 달도 행이 있다")
        void monthsAndGaps() {
            var items = List.of(
                paid("2026-11-20", 100, "2027-01-05", 100),  // 계획 11월, 집행 1월
                planned("2027-03-10", 200)                   // 2월은 빈 달
            );

            List<MonthRow> rows = PaymentCalculator.monthly(items, null);

            assertThat(rows).extracting(MonthRow::month).containsExactly(
                YearMonth.of(2026, 11), YearMonth.of(2026, 12), YearMonth.of(2027, 1),
                YearMonth.of(2027, 2), YearMonth.of(2027, 3));
            MonthRow nov = rows.get(0);
            assertThat(nov.planned()).isEqualByComparingTo(won(100));
            assertThat(nov.executed()).isNull();
            MonthRow dec = rows.get(1);
            assertThat(dec.planned()).isNull();
            assertThat(dec.executed()).isNull();
            assertThat(dec.cumPlanned()).isEqualByComparingTo(won(100));
            MonthRow jan = rows.get(2);
            assertThat(jan.executed()).isEqualByComparingTo(won(100));
            assertThat(jan.cumRate()).isEqualByComparingTo("100.0");
            MonthRow mar = rows.get(4);
            assertThat(mar.cumPlanned()).isEqualByComparingTo(won(300));
            assertThat(mar.cumExecuted()).isEqualByComparingTo(won(100));
            assertThat(mar.remaining()).isEqualByComparingTo(won(200));
        }

        @Test
        @DisplayName("계획보다 많이 집행 → 잔여 음수")
        void overspendNegativeRemaining() {
            List<MonthRow> rows = PaymentCalculator.monthly(List.of(paid("2026-11-01", 100, "2026-11-02", 130)), null);

            assertThat(rows).hasSize(1);
            assertThat(rows.get(0).remaining()).isEqualByComparingTo(won(-30));
            assertThat(rows.get(0).cumRate()).isEqualByComparingTo("130.0");
        }

        @Test
        @DisplayName("집행만 먼저 있는 달은 누계 계획 0 → 누적 집행률 null")
        void executedBeforePlanned() {
            List<MonthRow> rows = PaymentCalculator.monthly(List.of(paid("2026-12-01", 100, "2026-11-15", 100)), null);

            assertThat(rows.get(0).month()).isEqualTo(YearMonth.of(2026, 11));
            assertThat(rows.get(0).cumRate()).isNull();
            assertThat(rows.get(1).cumRate()).isEqualByComparingTo("100.0");
        }

        @Test
        @DisplayName("입력 불완전 항목·계획일 없는 항목은 월별에서 빠진다")
        void incompleteExcluded() {
            var items = List.of(
                planned("2026-11-01", 100),
                new Item(LocalDate.of(2026, 12, 1), null, null, null, "OWN", false),
                new Item(null, won(500), null, null, "OWN", false)
            );

            List<MonthRow> rows = PaymentCalculator.monthly(items, null);

            assertThat(rows).extracting(MonthRow::month).containsExactly(YearMonth.of(2026, 11));
        }

        @Test
        @DisplayName("기준 이벤트가 있는 달은 isBaseEventMonth = true")
        void baseEventMonth() {
            var items = List.of(planned("2027-02-01", 10), planned("2027-04-01", 10));

            List<MonthRow> rows = PaymentCalculator.monthly(items, LocalDate.of(2027, 3, 1));

            assertThat(rows).extracting(MonthRow::baseEventMonth).containsExactly(false, true, false);
        }

        @Test
        @DisplayName("항목이 없으면 빈 목록")
        void empty() {
            assertThat(PaymentCalculator.monthly(List.of(), LocalDate.of(2027, 3, 1))).isEmpty();
        }
    }
}
