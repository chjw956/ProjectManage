package com.example.projtrack.evidence;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 증빙 누락 판정·집계 (slice-evidence.md §E, calc-rules §7) */
class EvidenceCalculatorTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 13);

    @Test
    @DisplayName("집행 항목: 실집행이 있고 미제출이면 누락. 계획만인 집행은 누락 아님")
    void paymentMissing() {
        assertThat(EvidenceCalculator.missing("MISSING", "PAYMENT", TODAY.minusDays(3), null, null, TODAY)).isTrue();
        assertThat(EvidenceCalculator.missing("MISSING", "PAYMENT", null, null, null, TODAY)).isFalse();
    }

    @Test
    @DisplayName("의무 일정: 완료 처리됐거나 기한이 지났고 미제출이면 누락. 기한 당일·미래는 아님")
    void obligationMissing() {
        assertThat(EvidenceCalculator.missing("MISSING", "OBLIGATION", null, TODAY.minusDays(1), TODAY.plusDays(10), TODAY)).isTrue();
        assertThat(EvidenceCalculator.missing("MISSING", "OBLIGATION", null, null, TODAY.minusDays(1), TODAY)).isTrue();
        assertThat(EvidenceCalculator.missing("MISSING", "OBLIGATION", null, null, TODAY, TODAY)).isFalse();
        assertThat(EvidenceCalculator.missing("MISSING", "OBLIGATION", null, null, TODAY.plusDays(5), TODAY)).isFalse();
    }

    @Test
    @DisplayName("제출·확인완료·해당없음은 누락이 아니다")
    void otherStatuses() {
        for (String s : List.of("SUBMITTED", "CONFIRMED", "NOT_APPLICABLE")) {
            assertThat(EvidenceCalculator.missing(s, "PAYMENT", TODAY.minusDays(3), null, null, TODAY)).isFalse();
            assertThat(EvidenceCalculator.missing(s, "OBLIGATION", null, TODAY, TODAY, TODAY)).isFalse();
        }
    }

    @Test
    @DisplayName("집계: 상태별 건수, 비목별 누락(집행 항목만, 미연결은 null 키), 의무 일정 누락은 따로")
    void summary() {
        var s = EvidenceCalculator.summarize(List.of(
            new EvidenceCalculator.Fact("PAYMENT", 4L, "MISSING", true),
            new EvidenceCalculator.Fact("PAYMENT", 4L, "MISSING", true),
            new EvidenceCalculator.Fact("PAYMENT", 4L, "SUBMITTED", false),
            new EvidenceCalculator.Fact("PAYMENT", null, "MISSING", true),
            new EvidenceCalculator.Fact("PAYMENT", 5L, "MISSING", false),   // 계획만 → 누락 아님
            new EvidenceCalculator.Fact("PAYMENT", 5L, "CONFIRMED", false),
            new EvidenceCalculator.Fact("OBLIGATION", null, "MISSING", true),
            new EvidenceCalculator.Fact("OBLIGATION", null, "NOT_APPLICABLE", false)));

        assertThat(s.total()).isEqualTo(8);
        assertThat(s.missing()).isEqualTo(4);
        assertThat(s.submitted()).isEqualTo(1);
        assertThat(s.confirmed()).isEqualTo(1);
        assertThat(s.notApplicable()).isEqualTo(1);
        assertThat(s.obligationMissing()).isEqualTo(1);
        assertThat(s.missingByLine()).containsEntry(4L, 2).containsEntry(null, 1).doesNotContainKey(5L);
    }

    @Test
    @DisplayName("빈 목록은 모두 0")
    void empty() {
        var s = EvidenceCalculator.summarize(List.of());
        assertThat(s.total()).isZero();
        assertThat(s.missingByLine()).isEmpty();
    }
}
