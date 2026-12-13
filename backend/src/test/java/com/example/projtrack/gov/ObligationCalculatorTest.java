package com.example.projtrack.gov;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 정부사업 의무 일정 (slice-evidence.md §A·§B). 상태·D-day·알림 단계는 저장하지 않고 계산한다 */
class ObligationCalculatorTest {

    static final LocalDate DEADLINE = LocalDate.of(2027, 2, 28);

    @Nested
    @DisplayName("상태")
    class StatusRule {
        @Test
        @DisplayName("완료일이 있으면 기한과 무관하게 DONE")
        void done() {
            assertThat(ObligationCalculator.status(DEADLINE, LocalDate.of(2027, 3, 5), DEADLINE.plusDays(10)))
                .isEqualTo(ObligationCalculator.Status.DONE);
        }

        @Test
        @DisplayName("기한 당일은 PENDING, 다음 날부터 OVERDUE")
        void overdueFromNextDay() {
            assertThat(ObligationCalculator.status(DEADLINE, null, DEADLINE)).isEqualTo(ObligationCalculator.Status.PENDING);
            assertThat(ObligationCalculator.status(DEADLINE, null, DEADLINE.plusDays(1))).isEqualTo(ObligationCalculator.Status.OVERDUE);
        }
    }

    @Test
    @DisplayName("D-day: 음수 = 남은 일수, 0 = 당일, 양수 = 지난 일수")
    void dDay() {
        assertThat(ObligationCalculator.dDay(DEADLINE, DEADLINE.minusDays(10))).isEqualTo(-10);
        assertThat(ObligationCalculator.dDay(DEADLINE, DEADLINE)).isZero();
        assertThat(ObligationCalculator.dDay(DEADLINE, DEADLINE.plusDays(3))).isEqualTo(3);
    }

    @Nested
    @DisplayName("알림 단계 (30·14·7일 전)")
    class ReminderRule {
        Integer stage(int daysLeft, Set<Integer> sent) {
            return ObligationCalculator.reminderStage(DEADLINE, null, DEADLINE.minusDays(daysLeft), sent);
        }

        @Test
        @DisplayName("각 단계 당일에 그 단계")
        void exactDays() {
            assertThat(stage(30, Set.of())).isEqualTo(30);
            assertThat(stage(14, Set.of(30))).isEqualTo(14);
            assertThat(stage(7, Set.of(30, 14))).isEqualTo(7);
        }

        @Test
        @DisplayName("30일보다 많이 남으면 없음")
        void tooEarly() {
            assertThat(stage(31, Set.of())).isNull();
        }

        @Test
        @DisplayName("이미 보낸 단계는 다시 보내지 않는다")
        void notTwice() {
            assertThat(stage(20, Set.of(30))).isNull();
            assertThat(stage(5, Set.of(30, 14, 7))).isNull();
        }

        @Test
        @DisplayName("놓친 날: 아직 안 보낸 가장 가까운 단계 하나만 (D-12에 켜지면 14일 알림)")
        void catchUpNearest() {
            assertThat(stage(12, Set.of())).isEqualTo(14);
            assertThat(stage(3, Set.of(30))).isEqualTo(7);
            assertThat(stage(0, Set.of())).isEqualTo(7);
        }

        @Test
        @DisplayName("더 가까운 단계를 이미 보냈으면 먼 단계는 보내지 않는다")
        void noOlderStageAfterNewer() {
            assertThat(stage(10, Set.of(7))).isNull();
        }

        @Test
        @DisplayName("완료됐거나 기한이 지났으면 없음")
        void doneOrOverdue() {
            assertThat(ObligationCalculator.reminderStage(DEADLINE, DEADLINE.minusDays(20), DEADLINE.minusDays(10), Set.of())).isNull();
            assertThat(ObligationCalculator.reminderStage(DEADLINE, null, DEADLINE.plusDays(1), Set.of())).isNull();
        }
    }
}
