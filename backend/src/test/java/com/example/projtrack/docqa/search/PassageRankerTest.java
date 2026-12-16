package com.example.projtrack.docqa.search;

import com.example.projtrack.docqa.search.PassageRanker.Candidate;
import com.example.projtrack.docqa.search.PassageRanker.Match;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 질문 해석(본문 검색용)·순위·일치 위치 (slice-evidence-qa.md §B 순위). 모든 내용은 가상이다 */
class PassageRankerTest {

    static final List<String> STOP = List.of("어디", "있어", "알려줘", "찾아줘");

    @Test
    @DisplayName("질문 단어: 꼬리말·기호·1글자 한글을 빼고, 토큰은 단어에서 만든다")
    void parse() {
        var q = PassageRanker.parse("선금 세금계산서 어디 있어?", STOP);
        assertThat(q.terms()).containsExactly("선금", "세금계산서");
        assertThat(q.tokens()).containsExactly("선금", "세금", "금계", "계산", "산서");

        var q2 = PassageRanker.parse("FAKE-2026 과제 협약 알려줘", STOP);
        assertThat(q2.terms()).containsExactly("fake", "2026", "과제", "협약");

        assertThat(PassageRanker.parse("어디 있어 원", STOP).tokens()).isEmpty();
    }

    @Test
    @DisplayName("점수: DB 순위 + 질문 단어가 그대로 들어 있으면 가산(띄어쓰기 무시) + 파일명 일치 가산")
    void score() {
        var q = PassageRanker.parse("검수조서 납품", STOP);
        double exact = PassageRanker.score(q, new Candidate(1, 10, "a.txt", null, "가상 검수조서 작성", 0.1));
        double spaced = PassageRanker.score(q, new Candidate(2, 10, "a.txt", null, "가상 검수 조서 작성", 0.1));
        double bigramOnly = PassageRanker.score(q, new Candidate(3, 10, "a.txt", null, "검수 일정과 조서", 0.1));
        double byName = PassageRanker.score(q, new Candidate(4, 11, "가상 검수조서.pdf", null, "작성일 기재", 0.1));
        assertThat(exact).isEqualTo(spaced);
        assertThat(exact).isGreaterThan(bigramOnly);
        assertThat(byName).isGreaterThan(bigramOnly);
    }

    @Test
    @DisplayName("상위 5개, 한 파일에서 최대 2개. 점수가 같으면 문단 ID 순")
    void select() {
        var q = PassageRanker.parse("정산", STOP);
        List<Candidate> cs = List.of(
            new Candidate(1, 100, "f1", null, "정산", 0.9),
            new Candidate(2, 100, "f1", null, "정산", 0.8),
            new Candidate(3, 100, "f1", null, "정산", 0.7),   // 같은 파일 셋째 → 빠짐
            new Candidate(4, 200, "f2", null, "정산", 0.6),
            new Candidate(5, 300, "f3", null, "정산", 0.5),
            new Candidate(7, 400, "f4", null, "정산", 0.4),
            new Candidate(6, 400, "f4", null, "정산", 0.4),
            new Candidate(8, 500, "f5", null, "정산", 0.1));
        assertThat(PassageRanker.select(q, cs, 5, 2)).extracting(Candidate::chunkId).containsExactly(1L, 2L, 4L, 5L, 6L);
    }

    @Test
    @DisplayName("일치 위치: 질문 단어를 대소문자 무시로 찾고, 없으면 2글자 토큰을 찾는다. 겹치면 합친다")
    void matches() {
        var q = PassageRanker.parse("세금계산서 PoC", STOP);
        assertThat(PassageRanker.matches(q, "가상 세금계산서와 POC 결과")).containsExactly(new Match(3, 5), new Match(10, 3));

        var q2 = PassageRanker.parse("세금계산서", STOP);
        // 띄어 쓴 본문: 단어 그대로는 없으니 토큰(세금·금계·계산·산서) 중 있는 것만
        assertThat(PassageRanker.matches(q2, "세금 계산서 사본")).containsExactly(new Match(0, 2), new Match(3, 3));

        assertThat(PassageRanker.matches(PassageRanker.parse("정산", STOP), "정산 결과 정산")).containsExactly(new Match(0, 2), new Match(6, 2));
    }
}
