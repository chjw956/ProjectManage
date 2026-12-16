package com.example.projtrack.docqa.answer;

import com.example.projtrack.budget.BudgetService;
import com.example.projtrack.budget.dto.BudgetDtos;
import com.example.projtrack.collab.AttachmentService;
import com.example.projtrack.collab.dto.CollabDtos.AttachmentResponse;
import com.example.projtrack.docqa.interpret.QuestionInterpreter;
import com.example.projtrack.docqa.interpret.QuestionInterpreter.Entry;
import com.example.projtrack.docqa.interpret.QuestionInterpreter.Interpretation;
import com.example.projtrack.docqa.interpret.QuestionInterpreter.Kind;
import com.example.projtrack.docqa.web.DocQaDtos.Action;
import com.example.projtrack.docqa.web.DocQaDtos.AskItem;
import com.example.projtrack.docqa.web.DocQaDtos.Choice;
import com.example.projtrack.evidence.EvidenceService;
import com.example.projtrack.evidence.dto.EvidenceDtos;
import com.example.projtrack.gov.GovGrantService;
import com.example.projtrack.gov.ObligationService;
import com.example.projtrack.gov.dto.GovDtos;
import com.example.projtrack.gov.dto.ObligationDtos;
import com.example.projtrack.nas.NasFileRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static com.example.projtrack.docqa.interpret.QuestionInterpreter.*;

/**
 * 규칙 응답 (slice-evidence-qa.md §C "의도와 답"). 값은 모두 기존 서비스에서 꺼낸다:
 * 권한 검사·금액 가림({@code BudgetAmountMasker})·계산 규칙이 화면과 같다. 문장은 {@link AnswerTexts}의 고정 틀.
 */
@Component
@RequiredArgsConstructor
public class RuleAnswerer {

    static final int SHOWN = 10;
    static final int CHOICES = 5;

    private final EvidenceService evidence;
    private final ObligationService obligations;
    private final GovGrantService grants;
    private final BudgetService budget;
    private final AttachmentService attachments;
    private final NasFileRegistry registry;

    /** 규칙 응답 결과. {@code choices}가 있으면 되묻기 */
    public record Result(String message, List<AskItem> items, List<Choice> choices, List<Choice> followUps) {}

    /** 추천 질문 (첫 화면·도움말) */
    public static List<String> suggestions(String projectType) {
        if ("GOV".equals(projectType)) {
            return List.of("증빙 누락 보여줘", "다음 보고 기한 언제야?", "확인 대기 증빙 있어?", "비목별 집행률 알려줘",
                "지연된 집행 있어?");
        }
        return List.of("지연된 집행 있어?", "선금 언제 집행돼?", "계약서에서 납품일 찾아줘");
    }

    public Result answer(long projectId, String projectType, Interpretation in, List<Entry> dictionary, String question) {
        Result r = switch (in.intent()) {
            case HELP -> new Result(AnswerTexts.HELP, List.of(), suggestions(projectType).stream()
                .map(s -> new Choice(s, new Action(null, s, null, null, null))).toList(), List.of());
            case EVIDENCE_MISSING -> evidenceList(projectId, in, dictionary, true);
            case EVIDENCE_UNCONFIRMED -> evidenceList(projectId, in, dictionary, false);
            case EVIDENCE_FIND -> evidenceFind(projectId, in, dictionary, question);
            case OBLIGATION_NEXT -> obligationNext(projectId, in);
            case BUDGET_LINE_STATUS -> budgetLines(projectId, in);
            case PAYMENT_STATUS -> payments(projectId, projectType, in, dictionary);
            default -> throw new IllegalStateException("규칙 응답 의도가 아닙니다: " + in.intent());
        };
        if (HELP.equals(in.intent()) || !r.choices().isEmpty()) return r;
        List<Choice> follow = new ArrayList<>(r.followUps());
        follow.add(new Choice("본문에서도 찾기", new Action(FILE_SEARCH, question, null, null, null)));
        return new Result(r.message(), r.items(), r.choices(), follow);
    }

    // ---------------------------------------------------------------- 증빙 누락·확인 대기

    private Result evidenceList(long projectId, Interpretation in, List<Entry> dict, boolean missing) {
        EvidenceDtos.Overview ov = evidence.overview(projectId, null, null);
        Predicate<EvidenceDtos.Item> scope = evidenceScope(in, dict);
        List<EvidenceDtos.Item> found = ov.items().stream()
            .filter(missing ? EvidenceDtos.Item::missing : i -> "SUBMITTED".equals(i.status()))
            .filter(scope)
            .sorted(Comparator.comparing(EvidenceDtos.Item::targetDate, Comparator.nullsLast(Comparator.naturalOrder())))
            .toList();
        String label = scopeLabel(in);
        List<AskItem> items = found.stream().limit(SHOWN).map(RuleAnswerer::evidenceItem).toList();
        if (missing) {
            List<String> byLine = label.isEmpty()
                ? ov.byLine().stream().map(l -> l.lineName() + " " + l.missing() + "건").toList() : List.of();
            List<Choice> follow = List.of(new Choice("확인 대기 증빙 보기", new Action(EVIDENCE_UNCONFIRMED, null, null, null, null)));
            return new Result(AnswerTexts.evidenceMissing(label, found.size(), items.size(), byLine), items, List.of(), follow);
        }
        return new Result(AnswerTexts.evidenceUnconfirmed(label, found.size(), items.size()), items, List.of(), List.of());
    }

    /** 질문에서 찾은 증빙 유형·대상·비목·시기로 거른다 (찾은 것이 없으면 거르지 않는다) */
    private Predicate<EvidenceDtos.Item> evidenceScope(Interpretation in, List<Entry> dict) {
        Set<Long> types = ids(in.exact(Kind.EVIDENCE_TYPE));
        Set<Long> pays = ids(paymentTargets(in, dict));
        Set<Long> obls = ids(in.targets(Kind.OBLIGATION));
        Set<Long> lines = ids(in.targets(Kind.BUDGET_LINE));
        return i -> (types.isEmpty() || types.contains(i.evidenceTypeId()))
            && (pays.isEmpty() && obls.isEmpty()
                || "PAYMENT".equals(i.targetType()) && pays.contains(i.targetId())
                || "OBLIGATION".equals(i.targetType()) && obls.contains(i.targetId()))
            && (lines.isEmpty() || lines.contains(i.budgetLineId()))
            && (in.period() == null || in.period().contains(i.targetDate()));
    }

    // ---------------------------------------------------------------- 증빙 파일 위치

    private Result evidenceFind(long projectId, Interpretation in, List<Entry> dict, String question) {
        Set<Long> types = ids(in.exact(Kind.EVIDENCE_TYPE));
        List<Entry> targets = new ArrayList<>(paymentTargets(in, dict));
        targets.addAll(in.targets(Kind.OBLIGATION));
        if (types.isEmpty()) {
            if (targets.isEmpty()) return new Result(AnswerTexts.EVIDENCE_NEED_TARGET, List.of(), List.of(), List.of());
            if (targets.size() > 1) return whichOne(targets, question);
        }
        List<EvidenceDtos.Item> found = evidence.overview(projectId, null, null).items().stream()
            .filter(evidenceScope(in, dict))
            .sorted(Comparator.comparing(EvidenceDtos.Item::targetDate, Comparator.nullsLast(Comparator.naturalOrder())))
            .toList();
        List<AskItem> items = new ArrayList<>();
        int shown = 0;
        for (EvidenceDtos.Item i : found) {
            if (shown++ >= SHOWN) break;
            items.add(evidenceItem(i));
            if (i.fileCount() > 0) items.addAll(files(projectId, i.evidenceItemId()));
        }
        String message;
        if (found.size() == 1) {
            EvidenceDtos.Item i = found.get(0);
            message = AnswerTexts.evidenceOne(i.targetName(), i.typeName(), i.status(), i.targetType(), i.targetDate(),
                i.missing(), (int) items.stream().filter(a -> "FILE".equals(a.kind())).count());
        } else {
            String typeName = types.size() == 1 ? in.exact(Kind.EVIDENCE_TYPE).get(0).name() : null;
            message = AnswerTexts.evidenceMany(typeName, found.size(), Math.min(found.size(), SHOWN));
        }
        return new Result(message, items, List.of(), List.of());
    }

    private Result whichOne(List<Entry> targets, String question) {
        List<Choice> choices = targets.stream().limit(CHOICES)
            .map(e -> new Choice(choiceLabel(e), new Action(EVIDENCE_FIND, question, targetType(e.kind()), e.id(), null)))
            .toList();
        return new Result(AnswerTexts.WHICH_ONE, List.of(), choices, List.of());
    }

    private List<AskItem> files(long projectId, long evidenceItemId) {
        return attachments.list(projectId, "EVIDENCE", evidenceItemId).stream().map(a -> fileItem(projectId, a)).toList();
    }

    private AskItem fileItem(long projectId, AttachmentResponse a) {
        if ("NAS".equals(a.source())) {
            String key = registry.register(projectId, Path.of(a.location()));
            return new AskItem("FILE", a.documentId(), a.title(), a.location(), null, key, a.location(), null);
        }
        return new AskItem("FILE", a.documentId(), a.title(), a.location(), null, null, null, a.location());
    }

    private static AskItem evidenceItem(EvidenceDtos.Item i) {
        String where = "OBLIGATION".equals(i.targetType())
            ? "의무 일정 · 기한 " + i.targetDate()
            : "집행 항목 · " + (i.targetDate() == null ? "일자 미정" : i.targetDate().toString());
        if (i.budgetLineName() != null) where += " · " + i.budgetLineName();
        return new AskItem("EVIDENCE", i.evidenceItemId(), i.targetName() + " · " + i.typeName(), where, i.status(),
            null, null, null);
    }

    // ---------------------------------------------------------------- 의무 일정

    private Result obligationNext(long projectId, Interpretation in) {
        ObligationDtos.ListResponse list = obligations.list(projectId);
        if (!list.hasGrant()) return new Result(AnswerTexts.NO_GRANT, List.of(), List.of(), List.of());
        Set<Long> targets = ids(in.targets(Kind.OBLIGATION));
        boolean named = !in.exact(Kind.OBLIGATION).isEmpty();
        List<ObligationDtos.Item> found = list.items().stream()
            .filter(o -> named || !"DONE".equals(o.status()))
            .filter(o -> targets.isEmpty() || targets.contains(o.obligationId()))
            .filter(o -> in.period() == null || in.period().contains(o.deadline()))
            .sorted(Comparator.comparing((ObligationDtos.Item o) -> "OVERDUE".equals(o.status()) ? 0 : 1)
                .thenComparing(ObligationDtos.Item::deadline))
            .toList();
        List<Choice> follow = List.of(new Choice("증빙 누락 보기", new Action(EVIDENCE_MISSING, null, null, null, null)));
        if (found.isEmpty()) {
            return new Result(AnswerTexts.obligationNone(scopeLabel(in)), List.of(), List.of(), follow);
        }
        Map<Long, Long> left = evidence.overview(projectId, null, null).items().stream()
            .filter(i -> "OBLIGATION".equals(i.targetType()))
            .filter(i -> "MISSING".equals(i.status()) || "SUBMITTED".equals(i.status()))
            .collect(Collectors.groupingBy(EvidenceDtos.Item::targetId, Collectors.counting()));
        List<AskItem> items = found.stream().limit(SHOWN).map(o -> new AskItem("OBLIGATION", o.obligationId(), o.title(),
            AnswerTexts.obligationSub(o.deadline(), o.dDay(), o.status(), left.getOrDefault(o.obligationId(), 0L).intValue()),
            o.status(), null, null, null)).toList();
        ObligationDtos.Item first = found.get(0);
        int overdue = (int) found.stream().filter(o -> "OVERDUE".equals(o.status())).count();
        String message = AnswerTexts.obligationNext(first.title(), first.deadline(), first.dDay(), overdue, found.size(), items.size());
        return new Result(message, items, List.of(), follow);
    }

    // ---------------------------------------------------------------- 비목

    private Result budgetLines(long projectId, Interpretation in) {
        GovDtos.Overview ov = grants.overview(projectId);
        if (ov.grant() == null) return new Result(AnswerTexts.NO_GRANT, List.of(), List.of(), List.of());
        Set<Long> targets = ids(in.targets(Kind.BUDGET_LINE));
        List<GovDtos.Line> lines = ov.lines().stream()
            .filter(l -> targets.isEmpty() || targets.contains(l.lineId())).toList();
        List<AskItem> items = lines.stream().map(l -> new AskItem("BUDGET_LINE", l.lineId(), l.name(),
            AnswerTexts.budgetLineSub(l.executionRate(), l.paidCount(), l.budgetMillion(), l.executedMillion()),
            null, null, null, null)).toList();
        if (!targets.isEmpty() && lines.size() == 1) {
            GovDtos.Line l = lines.get(0);
            return new Result(AnswerTexts.budgetLineOne(l.name(), l.executionRate(), l.paidCount(), l.budgetMillion(),
                l.executedMillion(), l.remainingMillion()), items, List.of(), List.of());
        }
        return new Result(AnswerTexts.budgetLines(lines.size(), ov.executionRate()), items, List.of(), List.of());
    }

    // ---------------------------------------------------------------- 집행 항목

    private Result payments(long projectId, String projectType, Interpretation in, List<Entry> dict) {
        BudgetDtos.Overview ov = budget.overview(projectId,
            new BudgetService.Filter(null, null, null, null, in.delayedOnly() ? "DELAYED" : null));
        Set<Long> targets = ids(paymentTargets(in, dict));
        List<BudgetDtos.Payment> found = ov.items().stream()
            .filter(p -> targets.isEmpty() ? in.payType() == null || in.payType().equals(p.payType()) : targets.contains(p.paymentId()))
            .filter(p -> in.period() == null || in.period().contains(p.actualDate() != null ? p.actualDate() : p.plannedDate()))
            .toList();
        List<AskItem> items = found.stream().limit(SHOWN).map(p -> new AskItem("PAYMENT", p.paymentId(), p.name(),
            AnswerTexts.paymentSub(p.status(), p.plannedDate(), p.actualDate(), p.plannedMillion()), p.status(),
            null, null, null)).toList();
        if (found.size() == 1 && (!targets.isEmpty() || in.payType() != null)) {
            BudgetDtos.Payment p = found.get(0);
            Integer missing = null;
            if ("GOV".equals(projectType)) {
                missing = (int) evidence.overview(projectId, "PAYMENT", p.paymentId()).items().stream()
                    .filter(EvidenceDtos.Item::missing).count();
            }
            return new Result(AnswerTexts.paymentOne(p.name(), p.status(), p.plannedDate(), p.actualDate(),
                p.plannedMillion(), missing), items, List.of(), List.of());
        }
        String scope = AnswerTexts.scope(in.period() == null ? null : in.period().label(), payTypeLabel(in.payType()),
            in.delayedOnly() ? "지연된" : null);
        int delayed = (int) found.stream().filter(p -> "DELAYED".equals(p.status())).count();
        return new Result(AnswerTexts.payments(scope, found.size(), delayed, items.size()), items, List.of(), List.of());
    }

    // ---------------------------------------------------------------- 도우미

    /** 집행 항목 대상: 이름(전체·일부) → 없으면 선금·중도금·잔금 단어로 고른 항목 */
    private static List<Entry> paymentTargets(Interpretation in, List<Entry> dict) {
        List<Entry> t = in.targets(Kind.PAYMENT);
        if (!t.isEmpty() || in.payType() == null) return t;
        return dict.stream().filter(e -> e.kind() == Kind.PAYMENT && in.payType().equals(e.tag())).toList();
    }

    private static String scopeLabel(Interpretation in) {
        String target = in.exact().values().stream().flatMap(List::stream).map(Entry::name).findFirst().orElse(null);
        return AnswerTexts.scope(in.period() == null ? null : in.period().label(), target);
    }

    /** 집행 항목은 증빙 목록과 같이 구분을 붙인다 ("가상 서버 도입 선금") */
    private static String choiceLabel(Entry e) {
        String t = e.kind() == Kind.PAYMENT ? payTypeLabel(e.tag()) : null;
        return t == null ? e.name() : e.name() + " " + t;
    }

    private static String payTypeLabel(String payType) {
        return payType == null ? null : QuestionInterpreter.PAY_TYPES.entrySet().stream()
            .filter(e -> e.getValue().equals(payType)).map(Map.Entry::getKey).findFirst().orElse(null);
    }

    static String targetType(Kind k) {
        return switch (k) {
            case PAYMENT -> "PAYMENT";
            case OBLIGATION -> "OBLIGATION";
            case BUDGET_LINE -> "BUDGET_LINE";
            case EVIDENCE_TYPE -> "EVIDENCE_TYPE";
        };
    }

    private static Set<Long> ids(List<Entry> entries) {
        return entries.stream().map(Entry::id).filter(Objects::nonNull).collect(Collectors.toSet());
    }
}
