package com.example.projtrack.wa.draft;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.audit.AuditRecorder;
import com.example.projtrack.auth.policy.UserContext;
import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.evidence.EvidenceService;
import com.example.projtrack.gov.repository.BudgetLineRepository;
import com.example.projtrack.gov.repository.GovGrantRepository;
import com.example.projtrack.history.HistoryRecorder;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.repository.ProjectRepository;
import com.example.projtrack.wa.WaGuard;
import com.example.projtrack.wa.WaProperties;
import com.example.projtrack.wa.WaUnavailableException;
import com.example.projtrack.wa.txn.WaTxnStore;
import com.example.projtrack.wa.web.WaDtos.WaDraftPreviewResponse;
import com.example.projtrack.wa.web.WaDtos.WaDraftResponse;
import com.example.projtrack.wa.web.WaDtos.WaDraftSendInfo;
import com.example.projtrack.wa.web.WaDtos.WaDraftTxnItem;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * 법인카드 증적 기안 (slice-wa.md §F-5, WA-c1, 결정 C-26~C-34).
 *
 * <p>기안 API는 그룹웨어 쿠키로 인증하므로 사용자 브라우저가 부른다(C-26). 서버는 조건 검사·거래 잠금·본문 생성·
 * 감사 로그를 맡고, 브라우저(또는 HTML을 복사해 직접 기안한 PM)가 결과를 알려 온다.</p>
 *
 * <ul>
 *   <li>권한: 미리보기·기안·결과 표시는 <b>활성 PM</b>(C-12), 목록은 조회 권한. 기밀 {@code 403 SECRET}, 보관 사업은 쓰기 불가</li>
 *   <li>중복 차단: 거래 행을 잠그고 {@code wa_transaction.draft_id}가 비어 있는 것만 묶는다. 반려·취소하면 푼다</li>
 *   <li>본 것과 올리는 것이 같다: 기안할 때 본문을 다시 만들어 미리보기 해시와 비교한다(다르면 409 {@code CHANGED})</li>
 *   <li>기록: 올림 {@code WA_EVIDENCE_DRAFTED}, 결재완료 {@code WA_EVIDENCE_APPROVED}, 반려 {@code WA_EVIDENCE_REJECTED}
 *       (중요도 1), 취소 {@code WA_EVIDENCE_CANCELED}(0). 감사 로그 {@code WA_DRAFT}(단계·기안 ID·건수, 금액·본문 없음)</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WaDraftService {

    static final String REF = "WA_DRAFT";
    private static final int LIST_LIMIT = 100;

    private final ProjectAccessChecker access;
    private final WaGuard guard;
    private final WaProperties props;
    private final WaTxnStore txns;
    private final WaDraftStore store;
    private final DraftTemplates templates;
    private final ProjectRepository projects;
    private final GovGrantRepository grants;
    private final BudgetLineRepository lines;
    private final AppUserRepository users;
    private final EvidenceService evidence;
    private final HistoryRecorder history;
    private final AuditRecorder audit;
    private final Clock clock;

    // =========================================================================
    // 조회
    // =========================================================================

    @Transactional(readOnly = true)
    public List<WaDraftResponse> list(Long projectId) {
        access.checkRead(projectId);
        WaGuard.ProjectState s = guard.requireNotSecret(projectId);
        guard.requireEnabled();
        boolean act = canAct(projectId, s);
        List<WaDraftStore.Draft> ds = store.byProject(projectId, LIST_LIMIT);
        Map<Long, List<WaDraftStore.DraftTxn>> ts = store.txns(ds.stream().map(WaDraftStore.Draft::draftId).toList());
        return ds.stream().map(d -> view(d, ts.getOrDefault(d.draftId(), List.of()), act)).toList();
    }

    /** 다시 보내기·HTML 복사용. 활성 PM만 (본문에 금액이 있다) */
    @Transactional(readOnly = true)
    public WaDraftSendInfo sendInfo(Long projectId, Long draftId) {
        access.checkActivePm(projectId);
        WaGuard.ProjectState s = guard.requireNotSecret(projectId);
        guard.requireEnabled();
        WaDraftStore.Draft d = store.find(projectId, draftId).orElseThrow(() -> notFound(draftId));
        return sendInfo(d, view(d, store.txns(List.of(draftId)).getOrDefault(draftId, List.of()), canAct(projectId, s)));
    }

    // =========================================================================
    // 미리보기 → 기안 예약
    // =========================================================================

    /** 본문 미리보기. 저장·바깥 호출 없음 */
    @Transactional(readOnly = true)
    public WaDraftPreviewResponse preview(Long projectId, List<Long> txnIds) {
        Prepared p = prepare(projectId, txnIds, false);
        return new WaDraftPreviewResponse(p.html(), DraftTemplate.sha256(p.html()), p.rows().size(), p.warnings());
    }

    /**
     * 기안 예약: 거래를 잠그고 조건을 다시 검사한 뒤 본문 해시가 미리보기와 같으면 {@code PENDING} 기안을 만든다.
     * 응답의 값으로 브라우저가 그룹웨어 기안 API를 부른다 (C-26).
     */
    @Transactional
    public WaDraftSendInfo create(Long projectId, List<Long> txnIds, String previewHash) {
        Prepared p = prepare(projectId, txnIds, true);
        String sha = DraftTemplate.sha256(p.html());
        if (previewHash == null || !previewHash.equalsIgnoreCase(sha)) {
            throw new WaUnavailableException(HttpStatus.CONFLICT, "CHANGED",
                "미리보기 뒤 거래 내용이 바뀌었습니다. 미리보기를 다시 확인하세요.");
        }
        String empNo = users.findById(p.user().userId()).map(u -> u.getEmpNo()).filter(e -> e != null && !e.isBlank())
            .orElseThrow(() -> new IllegalArgumentException("사번이 없는 계정은 기안할 수 없습니다. 관리자에게 e-HR 사번 연결을 요청하세요."));
        List<Long> ids = p.rows().stream().map(WaTxnStore.Row::txnId).toList();
        Long draftId = store.insert(projectId, p.user().userId(), empNo, props.draftOriginId(), p.html(), sha,
            p.template().label(), ids, p.user().username());
        txns.setDraft(ids, draftId);
        audit(p.user(), projectId, "RESERVED", draftId, ids.size(), null);
        log.info("WA 증적 기안 예약: 사업 {}, 기안 {}, 거래 {}건", projectId, draftId, ids.size());
        return freshSendInfo(projectId, draftId);
    }

    // =========================================================================
    // 결과 알림
    // =========================================================================

    /**
     * 올라감: 브라우저 호출 성공(API) 또는 직접 기안(MANUAL). 이미 올라간 기안이면 비어 있는 문서 번호만 채운다(기록 없음).
     */
    @Transactional
    public WaDraftResponse sent(Long projectId, Long draftId, String via, String docNo) {
        Act a = act(projectId, draftId);
        String no = text(docNo, 100, "문서 번호");
        if (no != null && store.docNoTaken(no, draftId)) throw new IllegalArgumentException("이미 다른 기안에 쓴 문서 번호입니다: " + no);
        WaDraftStore.Draft d = a.draft();
        if ("DRAFTED".equals(d.status()) || "APPROVED".equals(d.status())) {
            if (d.waDraftNo() != null || no == null) throw new IllegalArgumentException("이미 올라간 기안입니다.");
            store.setDocNo(draftId, no, a.user().username());
            return reload(projectId, draftId, a);
        }
        String v = via == null ? null : via.strip().toUpperCase(Locale.ROOT);
        if (!"API".equals(v) && !"MANUAL".equals(v)) throw new IllegalArgumentException("via는 API·MANUAL 중 하나입니다.");
        requireMove(d, "DRAFTED");
        store.markDrafted(draftId, v, no, a.user().username());
        List<Long> ids = store.txnIds(draftId);
        evidence.setWaEvidenceSubmitted(paymentIds(ids), true);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("waDraftNo", no);
        after.put("via", v);
        history.record(projectId, "WA_EVIDENCE_DRAFTED",
            "법인카드 증적 기안 (거래 " + ids.size() + "건" + (no == null ? "" : ", 문서 " + no) + ")",
            null, after, null, REF, draftId, HistoryRecorder.IMPORTANCE_NORMAL);
        audit(a.user(), projectId, "SENT", draftId, ids.size(), v);
        return reload(projectId, draftId, a);
    }

    /** 안 올라간 기안 취소 (사유 필수). 거래 잠금을 푼다 */
    @Transactional
    public WaDraftResponse cancel(Long projectId, Long draftId, String reason) {
        Act a = act(projectId, draftId);
        String why = required(reason, "취소 사유를 입력하세요.");
        requireMove(a.draft(), "CANCELED");
        store.decide(draftId, "CANCELED", why, a.user().username());
        List<Long> ids = release(draftId);
        history.record(projectId, "WA_EVIDENCE_CANCELED", "법인카드 증적 기안 취소 (거래 " + ids.size() + "건)",
            null, null, why, REF, draftId, HistoryRecorder.IMPORTANCE_ROUTINE);
        audit(a.user(), projectId, "CANCELED", draftId, ids.size(), null);
        return reload(projectId, draftId, a);
    }

    /** 결재 결과 표시 (C-29). 반려는 사유 필수, 거래 잠금을 풀고 증빙을 미제출로 되돌린다 */
    @Transactional
    public WaDraftResponse decide(Long projectId, Long draftId, String decision, String reason) {
        Act a = act(projectId, draftId);
        String to = decision == null ? null : decision.strip().toUpperCase(Locale.ROOT);
        if (!"APPROVED".equals(to) && !"REJECTED".equals(to)) throw new IllegalArgumentException("decision은 APPROVED·REJECTED 중 하나입니다.");
        String why = "REJECTED".equals(to) ? required(reason, "반려 사유를 입력하세요.") : text(reason, 1000, "메모");
        requireMove(a.draft(), to);
        store.decide(draftId, to, why, a.user().username());
        String label = a.draft().waDraftNo() == null ? "" : " " + a.draft().waDraftNo();
        if ("REJECTED".equals(to)) {
            List<Long> ids = release(draftId);
            evidence.setWaEvidenceSubmitted(paymentIds(ids), false);
            history.record(projectId, "WA_EVIDENCE_REJECTED", "법인카드 증적 기안" + label + " 반려", null, null, why, REF, draftId,
                HistoryRecorder.IMPORTANCE_NORMAL);
        } else {
            history.record(projectId, "WA_EVIDENCE_APPROVED", "법인카드 증적 기안" + label + " 결재완료", null, null, why, REF, draftId,
                HistoryRecorder.IMPORTANCE_NORMAL);
        }
        audit(a.user(), projectId, to, draftId, a.draft().txnCount(), null);
        return reload(projectId, draftId, a);
    }

    // =========================================================================
    // 내부
    // =========================================================================

    private record Prepared(UserContext user, Project project, DraftTemplate template, List<WaTxnStore.Row> rows, String html,
                            List<String> warnings) {}

    private record Act(UserContext user, WaGuard.ProjectState state, WaDraftStore.Draft draft) {}

    /** 권한·조건 검사 후 본문을 만든다. lock이면 거래 행을 잠가 읽는다 */
    private Prepared prepare(Long projectId, List<Long> txnIds, boolean lock) {
        UserContext user = access.checkActivePm(projectId);
        WaGuard.ProjectState s = guard.requireNotSecret(projectId);
        guard.requireNotArchived(s);
        guard.requireEnabled();
        if (txnIds == null || txnIds.isEmpty()) throw new IllegalArgumentException("기안할 거래를 고르세요.");
        LinkedHashSet<Long> ids = new LinkedHashSet<>(txnIds);
        if (ids.contains(null)) throw new IllegalArgumentException("거래 ID가 비어 있습니다.");
        if (ids.size() > DraftRules.MAX_TXNS) throw new IllegalArgumentException("한 기안에는 거래를 " + DraftRules.MAX_TXNS + "건까지 넣을 수 있습니다.");

        List<WaTxnStore.Row> rows = lock ? txns.lockAll(ids) : ids.stream().map(txns::find).flatMap(java.util.Optional::stream).toList();
        List<WaTxnStore.Row> mine = rows.stream().filter(r -> projectId.equals(r.projectId())).toList();
        if (mine.size() != ids.size()) {
            throw new NoSuchElementException("이 사업에 연결된 거래가 아닙니다: " + ids.stream()
                .filter(id -> mine.stream().noneMatch(r -> r.txnId().equals(id))).toList());
        }
        Project project = projects.findById(projectId).orElseThrow();
        boolean gov = "GOV".equals(project.getType());
        List<String> problems = new ArrayList<>();
        for (WaTxnStore.Row r : mine) {
            String b = DraftRules.block(true, r.wa().waStatus(), gov, r.budgetLineId(), r.summary(), r.subItem(), r.draftId());
            if (b != null) problems.add(r.wa().merchant() + " (" + r.wa().usedOn() + "): " + b);
        }
        if (!problems.isEmpty()) throw new IllegalArgumentException("기안할 수 없는 거래가 있습니다. " + String.join(" / ", problems));

        Map<Long, String> lineNames = new LinkedHashMap<>();
        String taskNo = null;
        if (gov) {
            var g = grants.findByProjectId(projectId).orElse(null);
            if (g != null) {
                taskNo = g.getTaskNo();
                lines.findByGrantIdOrderByLineIdAsc(g.getGrantId()).forEach(l -> lineNames.put(l.getLineId(), l.getName()));
            }
        }
        List<WaTxnStore.Row> ordered = mine.stream()
            .sorted(Comparator.comparing((WaTxnStore.Row r) -> r.wa().usedOn()).thenComparing(WaTxnStore.Row::txnId)).toList();
        List<DraftTemplate.Row> docRows = ordered.stream().map(r -> new DraftTemplate.Row(
            r.budgetLineId() == null ? null : lineNames.get(r.budgetLineId()), r.subItem(), r.wa().usedOn(), r.wa().merchant(),
            r.wa().amount(), r.summary(), r.wa().waDocNo())).toList();
        DraftTemplate template = templates.forType(project.getType());
        String html = template.render(new DraftTemplate.Doc(project.getName(), taskNo, LocalDate.now(clock), docRows));
        List<String> warnings = new ArrayList<>();
        if (gov && (taskNo == null || taskNo.isBlank())) warnings.add("협약 과제번호가 비어 있습니다.");
        if (ordered.stream().anyMatch(r -> r.wa().waDocNo() == null)) warnings.add("원 결재번호가 없는 거래가 있습니다.");
        return new Prepared(user, project, template, ordered, html, warnings);
    }

    private Act act(Long projectId, Long draftId) {
        UserContext user = access.checkActivePm(projectId);
        WaGuard.ProjectState s = guard.requireNotSecret(projectId);
        guard.requireNotArchived(s);
        guard.requireEnabled();
        WaDraftStore.Draft d = store.lock(projectId, draftId).orElseThrow(() -> notFound(draftId));
        return new Act(user, s, d);
    }

    private static void requireMove(WaDraftStore.Draft d, String to) {
        if (!DraftRules.canMove(d.status(), to)) {
            throw new IllegalArgumentException("기안 상태 " + d.status() + "에서 " + to + "(으)로 바꿀 수 없습니다.");
        }
    }

    /** 이 기안이 잠근 거래를 푼다 (기안에 넣은 거래 목록은 남긴다) */
    private List<Long> release(Long draftId) {
        List<Long> ids = store.txnIds(draftId);
        List<Long> locked = ids.stream().map(txns::find).flatMap(java.util.Optional::stream)
            .filter(r -> draftId.equals(r.draftId())).map(WaTxnStore.Row::txnId).toList();
        txns.setDraft(locked, null);
        return ids;
    }

    private List<Long> paymentIds(List<Long> txnIds) {
        return txnIds.stream().map(txns::find).flatMap(java.util.Optional::stream).map(WaTxnStore.Row::paymentId)
            .filter(Objects::nonNull).toList();
    }

    private WaDraftResponse reload(Long projectId, Long draftId, Act a) {
        WaDraftStore.Draft d = store.find(projectId, draftId).orElseThrow();
        return view(d, store.txns(List.of(draftId)).getOrDefault(draftId, List.of()), canAct(projectId, a.state()));
    }

    private WaDraftSendInfo freshSendInfo(Long projectId, Long draftId) {
        WaDraftStore.Draft d = store.find(projectId, draftId).orElseThrow();
        return sendInfo(d, view(d, store.txns(List.of(draftId)).getOrDefault(draftId, List.of()), true));
    }

    private WaDraftSendInfo sendInfo(WaDraftStore.Draft d, WaDraftResponse view) {
        return new WaDraftSendInfo(view, d.bodyHtml(), d.drafterEmpNo(), d.originId(),
            "PENDING".equals(d.status()) ? props.draftUrl() : null);
    }

    private boolean canAct(Long projectId, WaGuard.ProjectState s) {
        return guard.enabled() && !s.archived() && access.isActivePm(projectId);
    }

    private static WaDraftResponse view(WaDraftStore.Draft d, List<WaDraftStore.DraftTxn> ts, boolean act) {
        return new WaDraftResponse(d.draftId(), d.status(), d.txnCount(),
            ts.stream().map(t -> new WaDraftTxnItem(t.txnId(), t.usedOn(), t.merchant(), t.last4())).toList(),
            d.drafterName(), d.waDraftNo(), d.sentVia(), d.createdAt(), d.draftedAt(), d.decidedAt(), d.decidedBy(),
            d.decidedReason(), act && !"REJECTED".equals(d.status()) && !"CANCELED".equals(d.status()));
    }

    private void audit(UserContext user, Long projectId, String step, Long draftId, int count, String via) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("step", step);
        detail.put("draftId", draftId);
        detail.put("txnCount", count);
        if (via != null) detail.put("sentVia", via);
        audit.event(user.userId(), user.username(), "WA_DRAFT", projectId, detail);
    }

    private static String required(String v, String message) {
        String s = text(v, 1000, "사유");
        if (s == null) throw new IllegalArgumentException(message);
        return s;
    }

    private static String text(String v, int max, String label) {
        if (v == null || v.isBlank()) return null;
        String s = v.strip();
        if (s.length() > max) throw new IllegalArgumentException(label + "는 " + max + "자 이내입니다.");
        return s;
    }

    private static NoSuchElementException notFound(Long draftId) {
        return new NoSuchElementException("WA draft not found: " + draftId);
    }
}
