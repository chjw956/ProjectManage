package com.example.projtrack.docqa.text;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** 문단 나누기 (slice-evidence-qa.md §A: 약 500자, 문단·줄바꿈 경계 우선, 위치 보존) */
class TextChunkerTest {

    private static String noSpace(String s) {
        return s.replaceAll("\\s+", "");
    }

    @Test
    @DisplayName("짧은 글은 문단 하나, 위치를 그대로 갖는다")
    void shortText() {
        var chunks = TextChunker.chunk(List.of(new TextSection("p.1", "가상 검수조서\n검수일 2026-04-28")));
        assertThat(chunks).hasSize(1);
        assertThat(chunks.getFirst().seq()).isZero();
        assertThat(chunks.getFirst().locator()).isEqualTo("p.1");
        assertThat(chunks.getFirst().content()).isEqualTo("가상 검수조서\n검수일 2026-04-28");
    }

    @Test
    @DisplayName("모든 문단은 500자 이하이고, 글자를 잃지 않는다")
    void limitAndNoLoss() {
        String para = "가상 사업의 납품 일정과 검수 절차를 정리한 문장입니다. ".repeat(12);   // 약 400자
        String text = String.join("\n\n", para, para, para, "짧은 마지막 문단");
        var chunks = TextChunker.chunk(List.of(new TextSection(null, text)));
        assertThat(chunks).allSatisfy(c -> assertThat(c.content().length()).isLessThanOrEqualTo(TextChunker.MAX_CHARS));
        assertThat(noSpace(chunks.stream().map(TextChunk::content).collect(Collectors.joining())))
            .isEqualTo(noSpace(text));
    }

    @Test
    @DisplayName("문단 경계에서 먼저 나눈다: 문단 둘이 합쳐 500자를 넘으면 문단 사이에서 끊는다")
    void paragraphBoundary() {
        String a = "가".repeat(300);
        String b = "나".repeat(300);
        var chunks = TextChunker.chunk(List.of(new TextSection(null, a + "\n\n" + b)));
        assertThat(chunks).extracting(TextChunk::content).containsExactly(a, b);
    }

    @Test
    @DisplayName("500자가 넘는 한 문단은 문장 끝이나 공백에서, 그것도 없으면 500자에서 자른다")
    void longParagraph() {
        String sentence = "가상 장비 도입 선금 집행을 완료했다. ";   // 22자
        String para = sentence.repeat(40);
        var chunks = TextChunker.chunk(List.of(new TextSection(null, para)));
        assertThat(chunks.size()).isGreaterThan(1);
        assertThat(chunks).allSatisfy(c -> {
            assertThat(c.content().length()).isLessThanOrEqualTo(TextChunker.MAX_CHARS);
            assertThat(c.content()).endsWith("했다.");
        });

        var hard = TextChunker.chunk(List.of(new TextSection(null, "가".repeat(1200))));
        assertThat(hard).extracting(c -> c.content().length()).containsExactly(500, 500, 200);
    }

    @Test
    @DisplayName("구역(페이지·시트)이 다르면 섞지 않고, 순번은 파일 전체에서 이어진다. 빈 구역은 버린다")
    void sectionsKeptApart() {
        var chunks = TextChunker.chunk(List.of(
            new TextSection("p.1", "첫 쪽"),
            new TextSection("p.2", "   \n "),
            new TextSection("p.3", "셋째 쪽")));
        assertThat(chunks).extracting(TextChunk::locator).containsExactly("p.1", "p.3");
        assertThat(chunks).extracting(TextChunk::seq).containsExactly(0, 1);
    }

    @Test
    @DisplayName("줄 끝 공백과 3줄 이상 빈 줄은 정리한다. NUL 같은 제어 문자는 뺀다")
    void cleanup() {
        var chunks = TextChunker.chunk(List.of(new TextSection(null, "가상  \u0000문서   \n\n\n\n둘째\t줄")));
        assertThat(chunks).extracting(TextChunk::content).containsExactly("가상  문서\n\n둘째\t줄");
    }
}
