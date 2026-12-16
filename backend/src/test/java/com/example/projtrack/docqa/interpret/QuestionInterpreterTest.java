package com.example.projtrack.docqa.interpret;

import com.example.projtrack.docqa.interpret.QuestionInterpreter.Entry;
import com.example.projtrack.docqa.interpret.QuestionInterpreter.Interpretation;
import com.example.projtrack.docqa.interpret.QuestionInterpreter.Kind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.List;

import static com.example.projtrack.docqa.interpret.QuestionInterpreter.*;
import static org.assertj.core.api.Assertions.assertThat;

/** 질문 해석 표 (slice-evidence-qa.md §C). 사전·이름은 모두 가상이다 */
class QuestionInterpreterTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 16); // 수요일

    static final List<Entry> DICT = List.of(
        new Entry(Kind.EVIDENCE_TYPE, 1, "세금계산서", List.of("세계", "계산서", "전자세금계산서"), null),
        new Entry(Kind.EVIDENCE_TYPE, 3, "검수조서", List.of("검수확인서", "검수보고서"), null),
        new Entry(Kind.EVIDENCE_TYPE, 4, "결과보고서", List.of(), null),
        new Entry(Kind.EVIDENCE_TYPE, 5, "회의록", List.of(), null),
        new Entry(Kind.EVIDENCE_TYPE, 7, "계약서", List.of(), null),
        new Entry(Kind.PAYMENT, 11, "가상 AI 서버 도입 선금", List.of(), "ADVANCE"),
        new Entry(Kind.PAYMENT, 12, "가상 데이터 라벨링 용역", List.of(), "INTERIM"),
        new Entry(Kind.PAYMENT, 13, "가상 클라우드 선금", List.of(), "ADVANCE"),
        new Entry(Kind.OBLIGATION, 21, "1차년도 중간보고"),
        new Entry(Kind.OBLIGATION, 22, "1차년도 사업비 정산"),
        new Entry(Kind.BUDGET_LINE, 31, "연구장비비"),
        new Entry(Kind.BUDGET_LINE, 32, "인건비")
    );

    static final QuestionInterpreter I = new QuestionInterpreter(null,
        List.of("정산=결산", "기한=마감일,마감,데드라인", "집행=지출", "증빙=증거자료,증빙서류"),
        List.of("어디", "어디에", "있어", "있나요", "알려줘", "알려", "보여줘", "찾아줘", "뭐야", "언제", "언제야", "어떻게", "주세요"));

    static Interpretation in(String q) {
        return I.interpret(q, DICT, TODAY);
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource(delimiter = '|', value = {
        "도움말 | HELP",
        "뭘 물어볼 수 있어? | HELP",
        "증빙 누락 보여줘 | EVIDENCE_MISSING",
        "빠진 증빙 있어? | EVIDENCE_MISSING",
        "세금계산서 미제출 건 | EVIDENCE_MISSING",
        "확인 안 된 증빙 | EVIDENCE_UNCONFIRMED",
        "확인 대기 증빙 있어? | EVIDENCE_UNCONFIRMED",
        "선금 세금계산서 어디 있어? | EVIDENCE_FIND",
        "세계 어디 있어 | EVIDENCE_FIND",
        "검수보고서 파일 | EVIDENCE_FIND",
        "라벨링 용역 증빙 어디 | EVIDENCE_FIND",
        "선금 증빙 어디 있어? | EVIDENCE_FIND",
        "다음 보고 기한 언제야? | OBLIGATION_NEXT",
        "마감 언제야? | OBLIGATION_NEXT",
        "1차년도 중간보고 언제까지야? | OBLIGATION_NEXT",
        "이번 달 결산 일정 | OBLIGATION_NEXT",
        "연구장비비 얼마나 썼어? | BUDGET_LINE_STATUS",
        "비목별 집행률 알려줘 | BUDGET_LINE_STATUS",
        "남은 예산 | BUDGET_LINE_STATUS",
        "가상 데이터 라벨링 용역 어떻게 됐어? | PAYMENT_STATUS",
        "선금 언제 집행돼? | PAYMENT_STATUS",
        "지연된 집행 있어? | PAYMENT_STATUS",
        "지출 내역 | PAYMENT_STATUS",
        "회의록에서 납품일 찾아줘 | FILE_SEARCH",
        "계약서에서 납품일 찾아줘 | FILE_SEARCH",
        "검수조서 납품일 어디 있어? | FILE_SEARCH",
        "세금계산서 공급가액 | FILE_SEARCH",
        "납품일이 적힌 문서 | FILE_SEARCH",
        "검수 결과 합격 | FILE_SEARCH",
        "아무 말 | FILE_SEARCH",
    })
    void intents(String question, String intent) {
        assertThat(in(question).intent()).isEqualTo(intent);
    }

    @Test
    @DisplayName("이름 전체: 긴 이름이 이기고 별칭도 찾는다. 겹치는 짧은 이름(세금계산서 안의 계산서)은 버린다")
    void exactTargets() {
        Interpretation r = in("가상 AI 서버 도입 선금 세금계산서 어디 있어?");
        assertThat(r.exact(Kind.PAYMENT)).extracting(Entry::id).containsExactly(11L);
        assertThat(r.exact(Kind.EVIDENCE_TYPE)).extracting(Entry::id).containsExactly(1L);
        assertThat(in("전자세금계산서").exact(Kind.EVIDENCE_TYPE)).extracting(Entry::id).containsExactly(1L);
        assertThat(in("세계 파일").exact(Kind.EVIDENCE_TYPE)).extracting(Entry::id).containsExactly(1L);
    }

    @Test
    @DisplayName("이름 일부: 질문 단어(조사 떼고)가 이름에 있으면 후보, 가장 많이 맞는 것만")
    void partialTargets() {
        assertThat(in("라벨링 용역은 집행됐어?").targets(Kind.PAYMENT)).extracting(Entry::id).containsExactly(12L);
        assertThat(in("중간보고 기한").targets(Kind.OBLIGATION)).extracting(Entry::id).containsExactly(21L);
        // 단서 단어(보고)·꼬리말은 후보를 만들지 않는다
        assertThat(in("다음 보고 기한 언제야?").targets(Kind.OBLIGATION)).isEmpty();
    }

    @Test
    @DisplayName("선금·중도금·잔금, 지연 단어")
    void payTypeAndDelay() {
        Interpretation r = in("선금 언제 집행돼?");
        assertThat(r.payType()).isEqualTo("ADVANCE");
        assertThat(r.delayedOnly()).isFalse();
        assertThat(in("지연된 잔금").payType()).isEqualTo("FINAL");
        assertThat(in("지연된 잔금").delayedOnly()).isTrue();
        // 이름 안의 "선금"은 구분 단어로 보지 않는다
        assertThat(in("가상 AI 서버 도입 선금 집행됐어?").payType()).isNull();
    }

    @Test
    @DisplayName("시기: 이번 주·이번 달·다음 달·n월·올해")
    void periods() {
        assertThat(in("이번 주 기한").period().from()).isEqualTo(LocalDate.of(2026, 12, 14));
        assertThat(in("이번 주 기한").period().to()).isEqualTo(LocalDate.of(2026, 12, 20));
        assertThat(in("이번 달 기한").period().from()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(in("이번 달 기한").period().to()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(in("다음 달 기한").period().from()).isEqualTo(LocalDate.of(2027, 1, 1));
        assertThat(in("3월 보고").period().label()).isEqualTo("3월");
        assertThat(in("3월 보고").period().to()).isEqualTo(LocalDate.of(2026, 3, 31));
        assertThat(in("올해 집행").period().to()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(in("다음 보고 기한").period()).isNull();
    }

    @Test
    @DisplayName("동의어: 오른쪽 단어를 왼쪽으로 바꾼 뒤 해석한다 (긴 변형 먼저)")
    void synonyms() {
        assertThat(in("마감일 언제야").intent()).isEqualTo(OBLIGATION_NEXT);
        assertThat(in("증거자료 누락").intent()).isEqualTo(EVIDENCE_MISSING);
        assertThat(QuestionInterpreter.parseSynonyms(List.of("기한=마감,마감일", "잘못된줄"))).hasSize(2)
            .first().satisfies(p -> assertThat(p[1]).isEqualTo("마감일"));
    }

    @Test
    @DisplayName("단서 단어 덮어쓰기: 설정한 묶음만 바뀐다")
    void keywordOverride() {
        var custom = new QuestionInterpreter(java.util.Map.of("EVIDENCE_MISSING", List.of("구멍")), List.of(), List.of());
        assertThat(custom.interpret("증빙 구멍", DICT, TODAY).intent()).isEqualTo(EVIDENCE_MISSING);
        assertThat(custom.interpret("증빙 누락", DICT, TODAY).intent()).isEqualTo(FILE_SEARCH);
        assertThat(custom.interpret("다음 기한", DICT, TODAY).intent()).isEqualTo(OBLIGATION_NEXT);
    }
}
