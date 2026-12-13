package com.example.projtrack.template;

import com.example.projtrack.template.TemplateCalculator.Dates;
import com.example.projtrack.template.TemplateCalculator.Spec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 사업 템플릿 일정 계산 (slice-admin.md §E). 기준일 + 오프셋(일), 기준점은 협약 시작(START)·종료(END) */
class TemplateCalculatorTest {

    static final LocalDate START = LocalDate.of(2027, 3, 1);
    static final LocalDate END = LocalDate.of(2028, 2, 29);   // 2028은 윤년

    @Nested
    @DisplayName("종료일 = 시작일 + 기간(개월) − 1일")
    class EndDate {
        @Test
        void plainYear() {
            assertThat(TemplateCalculator.endDate(LocalDate.of(2027, 1, 1), 12)).isEqualTo(LocalDate.of(2027, 12, 31));
            assertThat(TemplateCalculator.endDate(START, 12)).isEqualTo(END);
        }

        @Test
        @DisplayName("말일 시작은 달 길이를 넘지 않는다 (1/31 + 1개월 → 2/28, −1일 → 2/27)")
        void monthEnd() {
            assertThat(TemplateCalculator.endDate(LocalDate.of(2027, 1, 31), 1)).isEqualTo(LocalDate.of(2027, 2, 27));
        }

        @Test
        @DisplayName("기간은 1~120개월")
        void range() {
            assertThatThrownBy(() -> TemplateCalculator.endDate(START, 0)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> TemplateCalculator.endDate(START, 121)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("기준점·오프셋")
    class Resolve {
        @Test
        void startAndEndAnchors() {
            assertThat(TemplateCalculator.resolve("START", 0, START, END)).isEqualTo(START);
            assertThat(TemplateCalculator.resolve("START", 30, START, END)).isEqualTo(LocalDate.of(2027, 3, 31));
            assertThat(TemplateCalculator.resolve("END", -14, START, END)).isEqualTo(LocalDate.of(2028, 2, 15));
            assertThat(TemplateCalculator.resolve("END", 365, START, END)).isEqualTo(LocalDate.of(2029, 2, 28));
        }

        @Test
        void unknownAnchor() {
            assertThatThrownBy(() -> TemplateCalculator.resolve("MID", 0, START, END))
                .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("일정 계산")
    class Schedule {
        @Test
        @DisplayName("공정·Task는 시작·종료, 마일스톤·의무 일정은 한 날짜, 비목은 날짜 없음")
        void kinds() {
            Map<Long, Dates> d = TemplateCalculator.schedule(List.of(
                new Spec(1L, "PROCESS", null, "START", 0, 89),
                new Spec(2L, "MILESTONE", null, "START", 45, null),
                new Spec(3L, "OBLIGATION", null, "END", 30, null),
                new Spec(4L, "BUDGET_LINE", null, "START", null, null)), START, END);
            assertThat(d.get(1L)).isEqualTo(new Dates(START, LocalDate.of(2027, 5, 29)));
            assertThat(d.get(2L)).isEqualTo(new Dates(LocalDate.of(2027, 4, 15), LocalDate.of(2027, 4, 15)));
            assertThat(d.get(3L).start()).isEqualTo(LocalDate.of(2028, 3, 30));
            assertThat(d).doesNotContainKey(4L);
        }

        @Test
        @DisplayName("Task가 공정 기간을 넘으면 공정 기간을 늘린다 (양쪽 모두)")
        void processCoversTasks() {
            Map<Long, Dates> d = TemplateCalculator.schedule(List.of(
                new Spec(1L, "PROCESS", null, "START", 10, 20),
                new Spec(2L, "TASK", 1L, "START", 5, 15),
                new Spec(3L, "TASK", 1L, "START", 12, 40)), START, END);
            assertThat(d.get(1L)).isEqualTo(new Dates(START.plusDays(5), START.plusDays(40)));
            assertThat(d.get(2L)).isEqualTo(new Dates(START.plusDays(5), START.plusDays(15)));
        }

        @Test
        @DisplayName("공정·Task의 종료 오프셋이 없으면 시작과 같은 날")
        void noEndOffset() {
            var d = TemplateCalculator.schedule(List.of(new Spec(1L, "PROCESS", null, "START", 7, null)), START, END);
            assertThat(d.get(1L)).isEqualTo(new Dates(START.plusDays(7), START.plusDays(7)));
        }

        @Test
        @DisplayName("종료가 시작보다 앞서면 400")
        void endBeforeStart() {
            assertThatThrownBy(() -> TemplateCalculator.schedule(List.of(
                new Spec(1L, "PROCESS", null, "START", 10, 5)), START, END))
                .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    @DisplayName("사업 날짜 → 오프셋: 기준일과의 날짜 차이 (기존 사업에서 템플릿 만들기)")
    void offsetOf() {
        assertThat(TemplateCalculator.offset(START, LocalDate.of(2027, 3, 31))).isEqualTo(30);
        assertThat(TemplateCalculator.offset(START, LocalDate.of(2027, 2, 27))).isEqualTo(-2);
    }
}
