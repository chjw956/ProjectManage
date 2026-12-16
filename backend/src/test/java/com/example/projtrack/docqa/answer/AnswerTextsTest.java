package com.example.projtrack.docqa.answer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 규칙 응답 문장 틀 고정 (slice-evidence-qa.md §C). 금액 null = 금액 권한 없음 */
class AnswerTextsTest {

    static final LocalDate D = LocalDate.of(2026, 4, 28);

    @Test
    @DisplayName("조사: 받침 있으면 은, 없으면 는")
    void josa() {
        assertThat(AnswerTexts.josa("세금계산서", "은", "는")).isEqualTo("는");
        assertThat(AnswerTexts.josa("회의록", "은", "는")).isEqualTo("은");
        assertThat(AnswerTexts.josa("ABC", "은", "는")).isEqualTo("는");
        assertThat(AnswerTexts.josa("1", "은", "는")).isEqualTo("은");
    }

    @Test
    @DisplayName("증빙 1건: 상태·실집행일·기한·파일")
    void evidenceOne() {
        assertThat(AnswerTexts.evidenceOne("가상 AI 서버 도입 선금", "세금계산서", "MISSING", "PAYMENT", D, true, 0))
            .isEqualTo("가상 AI 서버 도입 선금의 세금계산서는 미제출입니다. 실집행일은 2026-04-28입니다.");
        assertThat(AnswerTexts.evidenceOne("가상 AI 서버 도입 선금", "검수조서", "SUBMITTED", "PAYMENT", D, false, 1))
            .isEqualTo("가상 AI 서버 도입 선금의 검수조서는 제출되어 확인을 기다리고 있습니다. 연결된 파일 1개를 아래에 붙였습니다.");
        assertThat(AnswerTexts.evidenceOne("1차년도 중간보고", "회의록", "CONFIRMED", "OBLIGATION", D, false, 2))
            .isEqualTo("1차년도 중간보고의 회의록은 확인완료입니다. 기한은 2026-04-28입니다. 연결된 파일 2개를 아래에 붙였습니다.");
    }

    @Test
    @DisplayName("증빙 누락·확인 대기 건수, 비목별, 앞 n건")
    void evidenceCounts() {
        assertThat(AnswerTexts.evidenceMissing("", 0, 0, List.of())).isEqualTo("증빙 누락이 없습니다.");
        assertThat(AnswerTexts.evidenceMissing("", 3, 3, List.of("연구장비비 1건", "미연결 2건")))
            .isEqualTo("증빙 누락 3건입니다. 비목별: 연구장비비 1건, 미연결 2건.");
        assertThat(AnswerTexts.evidenceMissing("이번 달 ", 12, 10, List.of()))
            .isEqualTo("이번 달 증빙 누락 12건입니다. 앞의 10건만 보여 줍니다.");
        assertThat(AnswerTexts.evidenceUnconfirmed("", 2, 2)).isEqualTo("제출됐지만 확인완료가 아닌 증빙 2건입니다.");
    }

    @Test
    @DisplayName("의무 일정: 다음 기한·기한 초과 먼저, D-day 표기")
    void obligations() {
        assertThat(AnswerTexts.obligationNext("1차년도 중간보고", LocalDate.of(2026, 12, 23), -7, 0, 2, 2))
            .isEqualTo("다음 기한은 1차년도 중간보고, 2026-12-23(D-7)입니다. 남은 일정은 모두 2건입니다.");
        assertThat(AnswerTexts.obligationNext("가상 정산", LocalDate.of(2026, 12, 10), 6, 1, 1, 1))
            .isEqualTo("기한을 넘긴 일정이 1건 있습니다. 가장 오래된 것은 가상 정산, 2026-12-10(D+6)입니다.");
        assertThat(AnswerTexts.dDay(0)).isEqualTo("D-day");
        assertThat(AnswerTexts.obligationSub(LocalDate.of(2026, 12, 23), -7, "PENDING", 2))
            .isEqualTo("기한 2026-12-23 · D-7 · 대기 · 남은 증빙 2건");
        assertThat(AnswerTexts.obligationNone("이번 달 ")).isEqualTo("이번 달 남은 의무 일정이 없습니다.");
    }

    @Test
    @DisplayName("비목: 금액 권한이 없으면(null) 금액 문장을 뺀다")
    void budgetLines() {
        assertThat(AnswerTexts.budgetLineOne("연구장비비", new BigDecimal("200.0"), 1, new BigDecimal("50"),
            new BigDecimal("100"), new BigDecimal("-50")))
            .isEqualTo("연구장비비 집행률은 200%입니다(집행 1건). 예산 50백만원 중 100백만원 집행, 잔액 -50백만원.");
        assertThat(AnswerTexts.budgetLineOne("연구장비비", new BigDecimal("35.5"), 1, null, null, null))
            .isEqualTo("연구장비비 집행률은 35.5%입니다(집행 1건).");
        assertThat(AnswerTexts.budgetLineOne("인건비", null, 0, null, null, null))
            .isEqualTo("인건비 집행률은 예산 미정입니다(집행 0건).");
        assertThat(AnswerTexts.budgetLineSub(new BigDecimal("35.5"), 1, null, null)).isEqualTo("집행률 35.5% · 집행 1건");
    }

    @Test
    @DisplayName("집행 항목: 상태·계획일·실집행일·금액(권한자만)·증빙 누락(정부사업만)")
    void payments() {
        assertThat(AnswerTexts.paymentOne("가상 데이터 라벨링 용역", "DELAYED", LocalDate.of(2026, 10, 31), null, null, 1))
            .isEqualTo("가상 데이터 라벨링 용역은 지연입니다. 계획일 2026-10-31, 실집행 전. 증빙 누락 1건.");
        assertThat(AnswerTexts.paymentOne("가상 선금", "PAID", D, D, new BigDecimal("60"), null))
            .isEqualTo("가상 선금은 집행입니다. 계획일 2026-04-28, 실집행일 2026-04-28, 계획금액 60백만원.");
        assertThat(AnswerTexts.payments("지연된 ", 2, 2, 2)).isEqualTo("지연된 집행 항목 2건입니다(지연 2건).");
        assertThat(AnswerTexts.payments("", 0, 0, 0)).isEqualTo("집행 항목이 없습니다.");
    }
}
