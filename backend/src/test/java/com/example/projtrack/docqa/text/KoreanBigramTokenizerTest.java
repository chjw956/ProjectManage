package com.example.projtrack.docqa.text;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 한국어 2글자 토큰 (slice-evidence-qa.md §B, 결정 Q-11) */
class KoreanBigramTokenizerTest {

    @Test
    @DisplayName("2글자 단어는 그대로 토큰 하나")
    void twoLetterWord() {
        assertThat(KoreanBigramTokenizer.tokenize("검수")).containsExactly("검수");
        assertThat(KoreanBigramTokenizer.tokenize("정산 선금")).containsExactly("정산", "선금");
    }

    @Test
    @DisplayName("조사가 붙은 단어는 2글자씩 겹쳐 잘라 원래 단어 토큰이 들어 있다")
    void particleAttached() {
        assertThat(KoreanBigramTokenizer.tokenize("납품일이")).containsExactly("납품", "품일", "일이");
        assertThat(KoreanBigramTokenizer.tokenize("세금계산서를")).contains("세금", "금계", "계산", "산서", "서를");
    }

    @Test
    @DisplayName("1글자 한글 단어는 버린다")
    void singleHangulDropped() {
        assertThat(KoreanBigramTokenizer.tokenize("3억 원 및 기타")).containsExactly("3", "기타");
    }

    @Test
    @DisplayName("영문·숫자는 단어 그대로, 소문자로. 과제번호는 기호에서 나뉜다")
    void latinAndDigits() {
        assertThat(KoreanBigramTokenizer.tokenize("FAKE-2026-R&D-00001"))
            .containsExactly("fake", "2026", "r", "d", "00001");
        assertThat(KoreanBigramTokenizer.tokenize("PoC 2차")).containsExactly("poc", "2");
    }

    @Test
    @DisplayName("한글과 숫자가 붙어 있으면 따로 자른다")
    void mixedScript() {
        assertThat(KoreanBigramTokenizer.tokenize("2026년도 1차년도")).containsExactly("2026", "년도", "1", "차년", "년도");
    }

    @Test
    @DisplayName("NFKC 정규화: 전각 영문·숫자는 반각으로")
    void fullWidth() {
        assertThat(KoreanBigramTokenizer.tokenize("ＡＢＣ１２３")).containsExactly("abc123");
    }

    @Test
    @DisplayName("빈 값·기호만 있으면 토큰 없음")
    void empty() {
        assertThat(KoreanBigramTokenizer.tokenize(null)).isEmpty();
        assertThat(KoreanBigramTokenizer.tokenize("  ··· — ")).isEmpty();
    }

    @Test
    @DisplayName("tsvector 문자열: 토큰 순서대로 위치를 붙이고 같은 토큰은 위치를 모은다")
    void tsvectorLiteral() {
        assertThat(KoreanBigramTokenizer.toTsvector(List.of("검수", "조서", "검수")))
            .isEqualTo("'검수':1,3 '조서':2");
        assertThat(KoreanBigramTokenizer.toTsvector(List.of())).isEmpty();
    }

    @Test
    @DisplayName("tsvector 위치는 PostgreSQL 상한(16383)을 넘지 않는다")
    void tsvectorPositionCap() {
        var many = java.util.Collections.nCopies(20000, "가나");
        String lit = KoreanBigramTokenizer.toTsvector(many);
        assertThat(lit).startsWith("'가나':1,2,");
        assertThat(lit.split(",")).hasSizeLessThanOrEqualTo(256);
    }
}
