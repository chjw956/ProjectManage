package com.example.projtrack.docqa.text;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 금액 민감 표시 (slice-evidence-qa.md §D, 결정 Q-5 3·4) */
class AmountSensitivityTest {

    static final List<String> KEYWORDS = List.of("세금계산서", "거래명세", "견적", "계약", "정산", "집행");

    @ParameterizedTest
    @ValueSource(strings = {"가상_세금계산서_선금.pdf", "2026 견적서(가상).xlsx", "사업비 정산 내역.hwp", "ESTIMATE_계약서.docx"})
    @DisplayName("파일명에 설정 단어가 있으면 민감")
    void fileNameKeyword(String name) {
        assertThat(AmountSensitivity.fileNameSensitive(name, KEYWORDS)).isTrue();
    }

    @Test
    @DisplayName("파일명에 단어가 없으면 민감 아님. 띄어쓰기가 섞여도 찾는다")
    void fileNameNoKeyword() {
        assertThat(AmountSensitivity.fileNameSensitive("가상 회의록 1차.docx", KEYWORDS)).isFalse();
        assertThat(AmountSensitivity.fileNameSensitive("세금 계산서 사본.pdf", KEYWORDS)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "공급가액 1,000,000원", "합계 12,345,678 원", "금 3,000,000원정", "금3,500원", "₩ 500", "총액 ₩1,200,000",
        "선금 30,000,000원을 집행"})
    @DisplayName("문단 안에 금액 형식이 있으면 민감")
    void amountInText(String text) {
        assertThat(AmountSensitivity.textHasAmount(text)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"검수일 2026-04-28", "1,000개 납품", "3억 원 규모(형식 밖 — 남는 위험)", "원본 링크", "1000원"})
    @DisplayName("금액 형식이 아니면 민감 아님 (형식 밖 표기는 걸리지 않는다 — 알려진 한계)")
    void notAmount(String text) {
        assertThat(AmountSensitivity.textHasAmount(text)).isFalse();
    }
}
