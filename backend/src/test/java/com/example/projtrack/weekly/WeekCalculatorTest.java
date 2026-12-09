package com.example.projtrack.weekly;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WeekCalculatorTest {

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
        "2026-12-02, 2026-W49",   // 수요일
        "2026-11-30, 2026-W49",   // 월요일 (주 시작)
        "2026-12-06, 2026-W49",   // 일요일 (주 끝)
        "2027-01-01, 2026-W53",   // 연초가 전년도 마지막 주
        "2024-12-30, 2025-W01",   // 연말이 다음 해 1주차
    })
    void weekOf(LocalDate date, String week) {
        assertThat(WeekCalculator.weekOf(date)).isEqualTo(week);
    }

    @Test
    @DisplayName("주차 → 월요일·금요일, 이전 주차 (연도 경계 포함)")
    void mondayFriday() {
        assertThat(WeekCalculator.monday("2026-W49")).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(WeekCalculator.friday("2026-W49")).isEqualTo(LocalDate.of(2026, 12, 4));
        assertThat(WeekCalculator.monday("2025-W01")).isEqualTo(LocalDate.of(2024, 12, 30));
        assertThat(WeekCalculator.previous("2027-W01")).isEqualTo("2026-W53");
    }

    @Test
    @DisplayName("형식 오류·없는 주차는 거부")
    void invalid() {
        assertThatThrownBy(() -> WeekCalculator.monday("2026-49")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> WeekCalculator.monday("2026-W00")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> WeekCalculator.monday("2025-W53")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> WeekCalculator.monday(null)).isInstanceOf(IllegalArgumentException.class);
    }
}
