package com.example.projtrack.briefing;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.projtrack.briefing.BriefingAssembler.DecisionIn;
import com.example.projtrack.briefing.BriefingAssembler.DocIn;
import com.example.projtrack.briefing.BriefingAssembler.EventIn;
import com.example.projtrack.briefing.BriefingAssembler.Input;
import com.example.projtrack.briefing.BriefingAssembler.IssueIn;
import com.example.projtrack.briefing.BriefingAssembler.PersonIn;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 온보딩 브리핑 규칙 (slice-integration.md §C). DB 없음. */
class BriefingAssemblerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);
    private final BriefingAssembler assembler = new BriefingAssembler();

    private static Input input(List<EventIn> e, List<DecisionIn> d, List<IssueIn> i, List<DocIn> docs, List<PersonIn> p) {
        return new Input(e, d, i, docs, p);
    }

    @Test
    void 주요_이벤트는_최신순_10건() {
        List<EventIn> events = new ArrayList<>();
        for (int n = 1; n <= 12; n++) {
            events.add(new EventIn(n, TODAY.minusDays(20 - n), "DECISION", "e" + n));
        }
        events.add(new EventIn(99, TODAY.minusDays(8), "WEEKLY", "같은 날 나중 ID"));

        var r = assembler.assemble(input(events, List.of(), List.of(), List.of(), List.of()), TODAY);

        assertThat(r.events()).hasSize(10);
        assertThat(r.events().get(0).eventId()).isEqualTo(99);   // 날짜 같으면 ID 큰 것 먼저
        assertThat(r.events().get(1).eventId()).isEqualTo(12);
        assertThat(r.eventTotal()).isEqualTo(13);
    }

    @Test
    void 결정은_유효한_것만_최신순_5건() {
        List<DecisionIn> d = new ArrayList<>();
        for (int n = 1; n <= 6; n++) {
            d.add(new DecisionIn(n, TODAY.minusDays(10 - n), "결정" + n, "배경", "이유", "김가상", "VALID"));
        }
        d.add(new DecisionIn(7, TODAY, "폐기됨", null, "이유", "김가상", "DISCARDED"));
        d.add(new DecisionIn(8, TODAY, "변경됨", null, "이유", "김가상", "CHANGED"));

        var r = assembler.assemble(input(List.of(), d, List.of(), List.of(), List.of()), TODAY);

        assertThat(r.decisions()).extracting(DecisionIn::decisionId).containsExactly(6L, 5L, 4L, 3L, 2L);
        assertThat(r.validDecisionTotal()).isEqualTo(6);
    }

    @Test
    void 이슈는_등급_목표일_발생일_순_5건_기한초과_표시() {
        var issues = List.of(
            new IssueIn(1, "하급", "LOW", TODAY.minusDays(30), TODAY.minusDays(1), null),
            new IssueIn(2, "상급 목표일 미정", "HIGH", TODAY.minusDays(5), null, null),
            new IssueIn(3, "상급 목표일 빠름", "HIGH", TODAY.minusDays(1), TODAY.plusDays(3), "박가상"),
            new IssueIn(4, "중급", "MID", TODAY.minusDays(9), TODAY.minusDays(2), null),
            new IssueIn(5, "상급 기한 지남", "HIGH", TODAY.minusDays(9), TODAY.minusDays(2), null),
            new IssueIn(6, "하급2", "LOW", TODAY.minusDays(1), null, null));

        var r = assembler.assemble(input(List.of(), List.of(), issues, List.of(), List.of()), TODAY);

        assertThat(r.issues()).extracting(BriefingAssembler.IssueOut::issueId).containsExactly(5L, 3L, 2L, 4L, 1L);
        assertThat(r.issues().get(0).overdue()).isTrue();
        assertThat(r.issues().get(1).overdue()).isFalse();
        assertThat(r.issues().get(2).overdue()).isFalse();   // 목표일 미정은 초과 아님
        assertThat(r.openIssueTotal()).isEqualTo(6);
    }

    @Test
    void 문서는_연결_많은_순_같은_문서는_합쳐서_5건() {
        var docs = List.of(
            new DocIn(1, "계획서", "URL", "https://intra/1", 1, TODAY.minusDays(100)),
            new DocIn(2, "협약서", "NAS", "/nas/2", 2, TODAY.minusDays(90)),
            new DocIn(1, "계획서", "URL", "https://intra/1", 2, TODAY.minusDays(100)),   // 다른 대상에서 또 연결
            new DocIn(3, "회의록", "URL", "https://intra/3", 1, TODAY.minusDays(1)),
            new DocIn(4, "결과", "URL", "https://intra/4", 1, null),
            new DocIn(5, "검토서", "URL", "https://intra/5", 1, TODAY.minusDays(5)),
            new DocIn(6, "오래된 메모", "URL", "https://intra/6", 1, TODAY.minusDays(200)));

        var r = assembler.assemble(input(List.of(), List.of(), List.of(), docs, List.of()), TODAY);

        assertThat(r.documents()).extracting(BriefingAssembler.DocOut::documentId).containsExactly(1L, 2L, 3L, 5L, 6L);
        assertThat(r.documents().get(0).refCount()).isEqualTo(3);
    }

    @Test
    void 사람은_역할순_같은_역할은_최근_활동순_한_사람은_한_번() {
        var people = List.of(
            new PersonIn(3, "정가상", "품질팀", "MEMBER", 2),
            new PersonIn(4, "한가상", "재무팀", "APPROVER", 9),
            new PersonIn(2, "박가상", "개발팀", "MEMBER", 7),
            new PersonIn(1, "김가상", "디지털팀", "PM", 0),
            new PersonIn(2, "박가상", "개발팀", "PM", 7),      // 같은 사람이 PM이기도 함
            new PersonIn(5, "외부가상", null, "EXTERNAL", 0),
            new PersonIn(6, "가나다", "품질팀", "MEMBER", 2));

        var r = assembler.assemble(input(List.of(), List.of(), List.of(), List.of(), people), TODAY);

        assertThat(r.people()).extracting(PersonIn::userId).containsExactly(2L, 1L, 6L, 3L, 4L, 5L);
        assertThat(r.people().get(0).role()).isEqualTo("PM");
    }

    @Test
    void 빈_사업도_빈_목록으로() {
        var r = assembler.assemble(input(List.of(), List.of(), List.of(), List.of(), List.of()), TODAY);
        assertThat(r.events()).isEmpty();
        assertThat(r.decisions()).isEmpty();
        assertThat(r.issues()).isEmpty();
        assertThat(r.documents()).isEmpty();
        assertThat(r.people()).isEmpty();
        assertThat(r.openIssueTotal()).isZero();
    }
}
