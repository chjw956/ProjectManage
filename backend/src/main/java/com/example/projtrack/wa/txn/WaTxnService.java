package com.example.projtrack.wa.txn;

import com.example.projtrack.auth.BudgetAmountMasker;
import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.gov.domain.BudgetLine;
import com.example.projtrack.gov.repository.BudgetLineRepository;
import com.example.projtrack.gov.repository.GovGrantRepository;
import com.example.projtrack.history.HistoryRecorder;
import com.example.projtrack.project.repository.ProjectRepository;
import com.example.projtrack.wa.WaGuard;
import com.example.projtrack.wa.WaProperties;
import com.example.projtrack.wa.WaUnavailableException;
import com.example.projtrack.wa.card.CardMatch;
import com.example.projtrack.wa.card.WaCard;
import com.example.projtrack.wa.card.WaCardRepository;
import com.example.projtrack.wa.client.WaClientException;
import com.example.projtrack.wa.draft.DraftRules;
import com.example.projtrack.wa.draft.WaDraftStore;
import com.example.projtrack.wa.sync.WaSyncService;
import com.example.projtrack.wa.web.WaDtos.WaLineOption;
import com.example.projtrack.wa.web.WaDtos.WaMatchRequest;
import com.example.projtrack.wa.web.WaDtos.WaStatusResponse;
import com.example.projtrack.wa.web.WaDtos.WaSyncResult;
import com.example.projtrack.wa.web.WaDtos.WaTxnListResponse;
import com.example.projtrack.wa.web.WaDtos.WaTxnResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 사업의 법인카드 거래 보기·매칭·현황·지금 가져오기 (slice-wa.md §E·§G·§H, WA-a·WA-b).
 *
 * <ul>
 *   <li>보이는 거래 = 이 사업에 매칭된 거래(조회 권한자 모두) + 미매칭 거래(활성 PM은 사업 카드 전체, 카드 소지자는 자기 카드).
 *       다른 사업에 매칭된 거래는 빠진다 (결정 C-2·C-23)</li>
 *   <li>금액: 예산 금액 권한자, 또는 자기 카드 거래 (결정 C-13). 그 외 null</li>
 *   <li>매칭·적요·세목: 미매칭 거래는 활성 PM·소지자, 매칭된 거래는 쓰기 권한(PM·참여자)·소지자. 정부사업은 비목 필수 (C-10)</li>
 *   <li>기록: 첫 매칭·비목 변경 {@code WA_TXN_MATCHED}, 적요·세목 {@code WA_MEMO_SAVED} (중요도 0),
 *       해제 {@code WA_TXN_UNMATCHED} (집행 항목이 있으면 사유 필수, 중요도 1)</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WaTxnService {

    static final int LIMIT = 500;
    static final String REF = "WA_TXN";
    private static final Set<String> STATUSES = Set.of("PENDING", "APPROVED", "REJECTED", "CANCELED");
    private static final Set<String> MATCH_FILTERS = Set.of("MATCHED", "UNMATCHED");

    private final ProjectAccessChecker access;
    private final WaGuard guard;
    private final WaProperties props;
    private final WaCardRepository cards;
    private final WaTxnStore store;
    private final WaSyncService sync;
    private final WaPaymentLinker linker;
    private final HistoryRecorder history;
    private final ProjectRepository projects;
    private final GovGrantRepository grants;
    private final BudgetLineRepository lines;
    private final WaDraftStore drafts;

    @Transactional(readOnly = true)
    public WaStatusResponse status(Long projectId) {
        access.checkRead(projectId);
        WaGuard.ProjectState s = guard.requireNotSecret(projectId);
        List<WaCard> active = cards.findByProjectIdAndActiveTrue(projectId);
        boolean pm = access.isActivePm(projectId);
        Long me = access.requireActiveUser().userId();
        boolean holder = active.stream().anyMatch(c -> me.equals(c.getHolderUserId()));
        boolean writable = guard.enabled() && !s.archived();
        OffsetDateTime last = unmatched(active).stream().map(m -> m.row().syncedAt())
            .filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
        return new WaStatusResponse(guard.enabled(), writable && pm, writable && (pm || holder), active.size(), last,
            writable && pm, writable && pm ? props.draftUrl() : null);
    }

    @Transactional(readOnly = true)
    public WaTxnListResponse list(Long projectId, String status, Long cardId, String match) {
        access.checkRead(projectId);
        WaGuard.ProjectState state = guard.requireNotSecret(projectId);
        guard.requireEnabled();
        String st = upper(status);
        if (st != null && !STATUSES.contains(st)) {
            throw new IllegalArgumentException("status는 PENDING·APPROVED·REJECTED·CANCELED 중 하나입니다.");
        }
        String mf = upper(match);
        if (mf != null && !MATCH_FILTERS.contains(mf)) {
            throw new IllegalArgumentException("match는 MATCHED·UNMATCHED 중 하나입니다.");
        }
        Ctx ctx = ctx(projectId, state);
        List<WaCard> unmatchedCards = cards.findByProjectIdAndActiveTrue(projectId).stream()
            .filter(c -> ctx.pm() || ctx.me().equals(c.getHolderUserId()))
            .toList();

        List<Matched> rows = new ArrayList<>();
        if (!"UNMATCHED".equals(mf)) {
            List<WaCard> all = cards.findByProjectIdOrderByActiveDescLast4AscWaCardIdAsc(projectId);
            for (WaTxnStore.Row r : store.byProject(projectId, LIMIT)) rows.add(new Matched(r, cardOf(r, all).orElse(null)));
        }
        if (!"MATCHED".equals(mf)) rows.addAll(unmatched(unmatchedCards));

        Map<Long, String> draftStatuses = drafts.statuses(rows.stream().map(m -> m.row().draftId())
            .filter(Objects::nonNull).collect(Collectors.toSet()));
        List<WaTxnResponse> items = rows.stream()
            .filter(m -> st == null || st.equals(m.row().wa().waStatus()))
            .filter(m -> cardId == null || (m.card() != null && cardId.equals(m.card().getWaCardId())))
            .sorted(Comparator.comparing((Matched m) -> m.row().wa().usedOn()).reversed()
                .thenComparing(m -> m.row().txnId(), Comparator.reverseOrder()))
            .limit(LIMIT)
            .map(m -> toResponse(m, ctx, draftStatuses))
            .toList();
        return new WaTxnListResponse(items, !ctx.pm(), ctx.gov(),
            ctx.lineNames().entrySet().stream().map(e -> new WaLineOption(e.getKey(), e.getValue())).toList(),
            store.subItems(projectId));
    }

    /** 매칭·적요·세목 저장. 결재완료 거래는 집행 항목이 생긴다 */
    @Transactional
    public WaTxnResponse match(Long projectId, Long txnId, WaMatchRequest req) {
        access.checkRead(projectId);
        WaGuard.ProjectState state = guard.requireNotSecret(projectId);
        guard.requireNotArchived(state);
        guard.requireEnabled();
        Ctx ctx = ctx(projectId, state);
        WaTxnStore.Row r = store.lock(txnId).filter(x -> !x.matched() || projectId.equals(x.projectId()))
            .orElseThrow(() -> notFound(txnId));
        Matched m = visible(projectId, r).orElseThrow(() -> notFound(txnId));
        requireNoDraft(r);
        if (!canEdit(m, ctx)) {
            throw new AccessDeniedException(r.matched()
                ? "이 거래는 사업 참여자(PM·참여자)와 카드 소지자만 고칠 수 있습니다."
                : "아직 사업이 정해지지 않은 거래는 PM과 카드 소지자만 연결할 수 있습니다.");
        }

        Long lineId = req.budgetLineId();
        if (ctx.gov()) {
            if (ctx.lineNames().isEmpty()) throw new IllegalArgumentException("협약·비목을 먼저 등록하세요.");
            if (lineId == null) throw new IllegalArgumentException("정부사업은 비목을 골라야 합니다.");
            if (!ctx.lineNames().containsKey(lineId)) throw new IllegalArgumentException("이 사업 협약의 비목만 고를 수 있습니다.");
        } else if (lineId != null) {
            throw new IllegalArgumentException("사내 사업은 비목 없이 사업만 연결합니다.");
        }
        String summary = text(req.summary(), 200, "적요");
        String subItem = text(req.subItem(), 50, "세목");

        boolean first = !r.matched();
        boolean lineChanged = !first && !Objects.equals(r.budgetLineId(), lineId);
        boolean memoChanged = !Objects.equals(r.summary(), summary) || !Objects.equals(r.subItem(), subItem);
        String merchant = r.wa().merchant();

        store.saveMatch(txnId, projectId, lineId, summary, subItem, ctx.username(), first);
        if (first) {
            history.record(projectId, "WA_TXN_MATCHED", merchant + " 거래를 " + target(ctx, lineId) + "에 연결",
                null, lineState(ctx, lineId), null, REF, txnId, HistoryRecorder.IMPORTANCE_ROUTINE);
        } else if (lineChanged) {
            history.record(projectId, "WA_TXN_MATCHED", merchant + " 거래 비목 변경: " + ctx.lineNames().get(r.budgetLineId())
                    + " → " + ctx.lineNames().get(lineId),
                lineState(ctx, r.budgetLineId()), lineState(ctx, lineId), null, REF, txnId, HistoryRecorder.IMPORTANCE_ROUTINE);
        }
        if (memoChanged) {
            history.record(projectId, "WA_MEMO_SAVED", merchant + " 거래 적요 저장",
                memo(r.summary(), r.subItem()), memo(summary, subItem), null, REF, txnId, HistoryRecorder.IMPORTANCE_ROUTINE);
        }
        if (lineChanged && r.paymentId() != null) store.syncPaymentLine(r.paymentId(), lineId);
        linker.reconcile(txnId);

        WaTxnStore.Row saved = store.find(txnId).orElseThrow();
        return toResponse(new Matched(saved, m.card()), ctx, Map.of());
    }

    /** 매칭 해제. 집행 항목이 있으면 사유 필수, 집행 항목을 지운다 (다른 사업으로 옮길 때도 이렇게 푼 뒤 연결) */
    @Transactional
    public void unmatch(Long projectId, Long txnId, String reason) {
        access.checkRead(projectId);
        WaGuard.ProjectState state = guard.requireNotSecret(projectId);
        guard.requireNotArchived(state);
        guard.requireEnabled();
        Ctx ctx = ctx(projectId, state);
        WaTxnStore.Row r = store.lock(txnId).filter(x -> projectId.equals(x.projectId()))
            .orElseThrow(() -> notFound(txnId));
        List<WaCard> all = cards.findByProjectIdOrderByActiveDescLast4AscWaCardIdAsc(projectId);
        Matched m = new Matched(r, cardOf(r, all).orElse(null));
        requireNoDraft(r);
        if (!canEdit(m, ctx)) throw new AccessDeniedException("이 거래는 사업 참여자(PM·참여자)와 카드 소지자만 고칠 수 있습니다.");
        String why = reason == null || reason.isBlank() ? null : reason.strip();
        if (r.paymentId() != null && why == null) {
            throw new IllegalArgumentException("집행 항목이 생긴 거래입니다. 연결을 풀려면 사유를 입력하세요 (집행 항목이 지워집니다).");
        }
        if (r.paymentId() != null) linker.deletePayment(r, why);
        store.clearMatch(txnId, ctx.username());
        history.record(projectId, "WA_TXN_UNMATCHED", r.wa().merchant() + " 거래 연결 해제", lineState(ctx, r.budgetLineId()),
            null, why, REF, txnId, r.paymentId() != null ? HistoryRecorder.IMPORTANCE_NORMAL : HistoryRecorder.IMPORTANCE_ROUTINE);
    }

    /** 지금 가져오기: 활성 PM은 사업 카드 전체, 카드 소지자는 자기 카드만 */
    public WaSyncResult syncNow(Long projectId) {
        access.checkRead(projectId);
        guard.requireNotArchived(guard.requireNotSecret(projectId));
        guard.requireEnabled();
        Long me = access.requireActiveUser().userId();
        boolean pm = access.isActivePm(projectId);
        Set<String> last4s = cards.findByProjectIdAndActiveTrue(projectId).stream()
            .filter(c -> pm || me.equals(c.getHolderUserId()))
            .map(WaCard::getLast4).collect(Collectors.toSet());
        if (!pm && last4s.isEmpty()) {
            throw new AccessDeniedException("지금 가져오기는 이 사업의 PM과 등록된 카드 소지자만 할 수 있습니다.");
        }
        try {
            return sync.sync(last4s);
        } catch (WaClientException e) {
            log.warn("WA 지금 가져오기 실패: 사업 {}, {}", projectId, e.getMessage());
            throw WaUnavailableException.waError();
        }
    }

    // =========================================================================
    // 내부
    // =========================================================================

    record Matched(WaTxnStore.Row row, WaCard card) {}

    /** 요청 한 번의 판단 값 */
    private record Ctx(Long me, String username, boolean pm, boolean write, boolean amountRole, boolean writable, boolean gov,
                       Map<Long, String> lineNames) {}

    private Ctx ctx(Long projectId, WaGuard.ProjectState state) {
        var user = access.requireActiveUser();
        boolean gov = projects.findById(projectId).map(p -> "GOV".equals(p.getType())).orElse(false);
        Map<Long, String> names = new LinkedHashMap<>();
        if (gov) {
            grants.findByProjectId(projectId).ifPresent(g ->
                lines.findByGrantIdOrderByLineIdAsc(g.getGrantId()).forEach(l -> names.put(l.getLineId(), lineName(l))));
        }
        return new Ctx(user.userId(), user.username(), access.isActivePm(projectId), access.canWrite(projectId),
            access.canViewBudgetAmount(projectId), guard.enabled() && !state.archived(), gov, names);
    }

    private static boolean canEdit(Matched m, Ctx ctx) {
        if (!ctx.writable() || m.row().draftId() != null) return false;
        boolean own = m.card() != null && ctx.me().equals(m.card().getHolderUserId());
        return m.row().matched() ? ctx.write() || own : ctx.pm() || own;
    }

    private WaTxnResponse toResponse(Matched m, Ctx ctx, Map<Long, String> draftStatuses) {
        var r = m.row();
        var wa = r.wa();
        boolean own = m.card() != null && ctx.me().equals(m.card().getHolderUserId());
        boolean show = ctx.amountRole() || own;
        return new WaTxnResponse(r.txnId(), wa.usedOn(), wa.last4(), m.card() == null ? null : m.card().getWaCardId(),
            m.card() == null ? wa.last4() : m.card().label(), wa.merchant(),
            BudgetAmountMasker.won(wa.amount(), show), BudgetAmountMasker.won(wa.vatAmount(), show), !show, wa.waStatus(),
            wa.waDocNo(), wa.accountName(), wa.sapSummary(), r.syncedAt(), r.matched(), r.budgetLineId(),
            r.budgetLineId() == null ? null : ctx.lineNames().get(r.budgetLineId()), r.summary(), r.subItem(), r.paymentId(),
            WaTxnStatusCalculator.stage(r.matched(), wa.waStatus()).name(), canEdit(m, ctx), r.draftId(),
            r.draftId() == null ? null : draftStatuses.get(r.draftId()),
            DraftRules.block(r.matched(), wa.waStatus(), ctx.gov(), r.budgetLineId(), r.summary(), r.subItem(), r.draftId()));
    }

    /** 이 사업에서 볼 수 있는 거래인지: 이 사업에 매칭됐거나, 미매칭이고 사업 활성 카드의 것 */
    private Optional<Matched> visible(Long projectId, WaTxnStore.Row r) {
        if (r.matched()) {
            return Optional.of(new Matched(r, cardOf(r, cards.findByProjectIdOrderByActiveDescLast4AscWaCardIdAsc(projectId))
                .orElse(null)));
        }
        return cardOf(r, cards.findByProjectIdAndActiveTrue(projectId)).map(c -> new Matched(r, c));
    }

    /** 카드들의 미매칭 거래 (거래마다 처음 맞는 카드 하나) */
    private List<Matched> unmatched(List<WaCard> cs) {
        if (cs.isEmpty()) return List.of();
        Map<Long, Set<String>> emps = emps(cs);
        List<Matched> out = new ArrayList<>();
        for (WaTxnStore.Row r : store.byLast4(cs.stream().map(WaCard::getLast4).collect(Collectors.toSet()), LIMIT)) {
            if (r.matched()) continue;
            first(cs, emps, r).ifPresent(c -> out.add(new Matched(r, c)));
        }
        return out;
    }

    private Optional<WaCard> cardOf(WaTxnStore.Row r, List<WaCard> cs) {
        return cs.isEmpty() ? Optional.empty() : first(cs, emps(cs), r);
    }

    private Optional<WaCard> first(List<WaCard> cs, Map<Long, Set<String>> emps, WaTxnStore.Row r) {
        return cs.stream().filter(c -> CardMatch.belongs(c.getLast4(), c.getHolderUserId(), emps.get(c.getHolderUserId()),
            r.wa().last4(), r.wa().holderEmpNo(), props.holderInResponse())).findFirst();
    }

    private Map<Long, Set<String>> emps(List<WaCard> cs) {
        return guard.empNos(cs.stream().map(WaCard::getHolderUserId).filter(Objects::nonNull).collect(Collectors.toSet()));
    }

    /** 기안이 걸린 거래는 올라간 본문과 어긋나지 않게 고치지 못한다 (결정 C-34) */
    private static void requireNoDraft(WaTxnStore.Row r) {
        if (r.draftId() != null) {
            throw new IllegalArgumentException("증적 기안에 들어간 거래는 고치거나 연결을 풀 수 없습니다. 기안을 취소하거나 반려 처리한 뒤 고치세요.");
        }
    }

        private static String target(Ctx ctx, Long lineId) {
        return lineId == null ? "사업" : "비목 " + ctx.lineNames().get(lineId);
    }

    private static Map<String, Object> lineState(Ctx ctx, Long lineId) {
        Map<String, Object> m = new HashMap<>();
        m.put("budgetLine", lineId == null ? null : ctx.lineNames().get(lineId));
        return m;
    }

    private static Map<String, Object> memo(String summary, String subItem) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("summary", summary);
        m.put("subItem", subItem);
        return m;
    }

    private static String lineName(BudgetLine l) {
        return l.getName();
    }

    private static String text(String v, int max, String label) {
        if (v == null || v.isBlank()) return null;
        String s = v.strip();
        if (s.length() > max) throw new IllegalArgumentException(label + "는 " + max + "자 이내입니다.");
        return s;
    }

    private static String upper(String v) {
        return v == null || v.isBlank() ? null : v.strip().toUpperCase(Locale.ROOT);
    }

    private static NoSuchElementException notFound(Long txnId) {
        return new NoSuchElementException("WA transaction not found: " + txnId);
    }
}
