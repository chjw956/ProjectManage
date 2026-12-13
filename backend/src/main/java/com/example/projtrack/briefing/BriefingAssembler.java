package com.example.projtrack.briefing;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 온보딩 브리핑 규칙 (순수 함수, slice-integration.md §C). AI 없이 정렬·상한만 정한다.
 *
 * <ul>
 *   <li>주요 이벤트: 최신순(날짜 → ID) {@value #EVENTS}건</li>
 *   <li>결정: 유효(VALID)만, 최신순 {@value #DECISIONS}건</li>
 *   <li>열린 이슈: 등급(상→중→하) → 목표일 빠른 순(미정은 뒤) → 발생일 → ID, {@value #ISSUES}건. 목표일이 오늘보다 앞서면 기한 초과</li>
 *   <li>문서: 같은 문서의 연결 수를 합쳐 많은 순 → 등록일 최근 순(미정은 뒤) → ID 큰 순, {@value #DOCS}건</li>
 *   <li>사람: 역할(PM → 참여 → 승인 → 외부) → 최근 활동 많은 순 → 이름. 한 사람은 가장 앞선 역할로 한 번</li>
 * </ul>
 */
@Component
public class BriefingAssembler {

    public static final int EVENTS = 10;
    public static final int DECISIONS = 5;
    public static final int ISSUES = 5;
    public static final int DOCS = 5;
    public static final int PEOPLE = 12;

    private static final List<String> GRADE_ORDER = List.of("HIGH", "MID", "LOW");
    private static final List<String> ROLE_ORDER = List.of("PM", "MEMBER", "APPROVER", "EXTERNAL");

    public record EventIn(long eventId, LocalDate date, String type, String summary) {}
    public record DecisionIn(long decisionId, LocalDate date, String content, String background, String reason,
                             String decider, String status) {}
    public record IssueIn(long issueId, String title, String grade, LocalDate occurredAt, LocalDate targetDate,
                          String assignee) {}
    /** 문서가 어떤 대상(결정·이벤트·이슈)에 연결된 한 묶음. 같은 문서가 여러 번 올 수 있다 */
    public record DocIn(long documentId, String title, String source, String location, int refCount,
                        LocalDate registeredAt) {}
    public record PersonIn(long userId, String name, String dept, String role, int recentActivity) {}

    public record Input(List<EventIn> events, List<DecisionIn> decisions, List<IssueIn> openIssues,
                        List<DocIn> documents, List<PersonIn> people) {}

    public record IssueOut(long issueId, String title, String grade, LocalDate targetDate, String assignee,
                           boolean overdue) {}
    public record DocOut(long documentId, String title, String source, String location, int refCount) {}

    public record Result(List<EventIn> events, int eventTotal, List<DecisionIn> decisions, int validDecisionTotal,
                         List<IssueOut> issues, int openIssueTotal, List<DocOut> documents, List<PersonIn> people) {}

    public Result assemble(Input in, LocalDate today) {
        List<EventIn> events = in.events().stream()
            .sorted(Comparator.comparing(EventIn::date).thenComparing(EventIn::eventId).reversed())
            .limit(EVENTS).toList();

        List<DecisionIn> valid = in.decisions().stream().filter(d -> "VALID".equals(d.status())).toList();
        List<DecisionIn> decisions = valid.stream()
            .sorted(Comparator.comparing(DecisionIn::date).thenComparing(DecisionIn::decisionId).reversed())
            .limit(DECISIONS).toList();

        List<IssueOut> issues = in.openIssues().stream()
            .sorted(Comparator.comparingInt((IssueIn i) -> rank(GRADE_ORDER, i.grade()))
                .thenComparing(IssueIn::targetDate, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(IssueIn::occurredAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparingLong(IssueIn::issueId))
            .limit(ISSUES)
            .map(i -> new IssueOut(i.issueId(), i.title(), i.grade(), i.targetDate(), i.assignee(),
                i.targetDate() != null && i.targetDate().isBefore(today)))
            .toList();

        Map<Long, DocIn> merged = new LinkedHashMap<>();
        for (DocIn d : in.documents()) {
            merged.merge(d.documentId(), d, (a, b) -> new DocIn(a.documentId(), a.title(), a.source(), a.location(),
                a.refCount() + b.refCount(), a.registeredAt()));
        }
        List<DocOut> documents = merged.values().stream()
            .sorted(Comparator.comparingInt(DocIn::refCount).reversed()
                .thenComparing(DocIn::registeredAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Comparator.comparingLong(DocIn::documentId).reversed()))
            .limit(DOCS)
            .map(d -> new DocOut(d.documentId(), d.title(), d.source(), d.location(), d.refCount()))
            .toList();

        Map<Long, PersonIn> byUser = new LinkedHashMap<>();
        for (PersonIn p : in.people()) {
            byUser.merge(p.userId(), p, (a, b) -> rank(ROLE_ORDER, b.role()) < rank(ROLE_ORDER, a.role()) ? b : a);
        }
        List<PersonIn> people = byUser.values().stream()
            .sorted(Comparator.comparingInt((PersonIn p) -> rank(ROLE_ORDER, p.role()))
                .thenComparing(Comparator.comparingInt(PersonIn::recentActivity).reversed())
                .thenComparing(PersonIn::name, Comparator.nullsLast(Comparator.naturalOrder())))
            .limit(PEOPLE).toList();

        return new Result(events, in.events().size(), decisions, valid.size(), issues, in.openIssues().size(),
            documents, people);
    }

    private static int rank(List<String> order, String v) {
        int i = order.indexOf(v);
        return i < 0 ? order.size() : i;
    }
}
