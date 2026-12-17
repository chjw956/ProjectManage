package com.example.projtrack.budget;

import com.example.projtrack.auth.BudgetAmountMasker;
import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.budget.PaymentCalculator.Item;
import com.example.projtrack.budget.domain.BaseEvent;
import com.example.projtrack.budget.domain.Payment;
import com.example.projtrack.budget.dto.BudgetDtos;
import com.example.projtrack.budget.repository.BaseEventRepository;
import com.example.projtrack.budget.repository.PaymentRepository;
import com.example.projtrack.collab.CollabCleanup;
import com.example.projtrack.gov.repository.BudgetLineRepository;
import com.example.projtrack.gov.repository.GovGrantRepository;
import com.example.projtrack.history.HistoryRecorder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;

/**
 * 예산 집행 현황 (design 4.11, slice-budget.md §A~§C).
 *
 * <ul>
 *   <li>조회: 사업 조회 권한. 금액은 {@code canViewBudgetAmount}만, 그 외에는 집행률·건수만</li>
 *   <li>기준 이벤트·집행 항목 쓰기: <b>활성 PM만</b> (결정 B-3)</li>
 *   <li>이력: 실집행 입력은 사유 없이 PAYMENT_EXECUTED, 계획 변경·실집행 수정·삭제·기준일 변경은 사유 필수</li>
 *   <li>타임라인 요약에는 금액을 넣지 않는다 (결정 B-7). 금액은 전·후 상태에만 남고 타임라인 API가 권한에 따라 지운다</li>
 *   <li>법인카드(WA) 집행 항목: 금액·날짜·비목은 WA가 기준이라 잠그고, 삭제 대신 법인카드 탭에서 연결을 푼다 (slice-wa.md 결정 C-22)</li>
 *   <li>잔액: 사업 전체 기준(필터 무관) 잔액 = 계획 − 집행, 예상 잔액 = 잔액 − 법인카드 예정액 (결정 C-10)</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class BudgetService {

    static final String REF_PAYMENT = "PAYMENT";
    private static final String WA = "WA";

    private static final Map<String, String> PAY_TYPE_LABEL = Map.of(
        "ADVANCE", "선금", "INTERIM", "중도금", "FINAL", "잔금", "OTHER", "기타");

    private final PaymentRepository paymentRepo;
    private final BaseEventRepository baseEventRepo;
    private final ProjectAccessChecker accessChecker;
    private final HistoryRecorder recorder;
    private final CollabCleanup collabCleanup;
    private final com.example.projtrack.evidence.EvidenceService evidenceService;
    private final GovGrantRepository grantRepo;
    private final BudgetLineRepository lineRepo;
    private final com.example.projtrack.wa.txn.WaTxnStore waTxns;
    private final Clock clock;

    /** 필터 (모두 선택). executor = "NONE"이면 미지정만 */
    public record Filter(String q, String payType, String executor, String timing, String status) {
        public static final Filter NONE = new Filter(null, null, null, null, null);
    }

    // =========================================================================
    // 조회
    // =========================================================================

    public BudgetDtos.Overview overview(Long projectId, Filter filter) {
        accessChecker.checkRead(projectId);
        boolean amount = accessChecker.canViewBudgetAmount(projectId);
        boolean canEdit = accessChecker.isActivePm(projectId);
        LocalDate today = LocalDate.now(clock);

        BaseEvent base = baseEventRepo.findByProjectId(projectId).orElse(null);
        LocalDate baseDate = base == null ? null : base.getPlannedDate();

        List<Payment> all = paymentRepo.findByProjectIdOrderByPlannedDateAscPaymentIdAsc(projectId);
        List<Payment> shown = all.stream().filter(p -> matches(p, filter, baseDate, today)).toList();
        List<Item> items = shown.stream().map(BudgetService::item).toList();

        var s = PaymentCalculator.summarize(items, today);
        var summary = new BudgetDtos.Summary(
            BudgetAmountMasker.million(s.plannedTotal(), amount),
            BudgetAmountMasker.million(s.executedTotal(), amount),
            PaymentCalculator.rate(s.plannedTotal(), s.executedTotal()),
            s.delayed(), !amount);
        var inputCheck = new BudgetDtos.InputCheck(s.needsCheck(), s.plannedAmountMissing(), s.executorMissing(),
            s.incompleteCount());
        List<BudgetDtos.MonthRow> monthly = PaymentCalculator.monthly(items, baseDate).stream()
            .map(r -> new BudgetDtos.MonthRow(r.month().toString(),
                BudgetAmountMasker.million(r.planned(), amount),
                BudgetAmountMasker.million(r.executed(), amount),
                BudgetAmountMasker.million(r.cumPlanned(), amount),
                BudgetAmountMasker.million(r.cumExecuted(), amount),
                BudgetAmountMasker.million(r.remaining(), amount),
                r.cumRate(), r.baseEventMonth()))
            .toList();

        return new BudgetDtos.Overview(toResponse(base), all.size(),
            shown.stream().map(p -> toResponse(p, baseDate, today, amount)).toList(),
            summary, inputCheck, monthly, canEdit, amount, balance(projectId, all, today, amount));
    }

    /** 사업 전체 잔액·예상 잔액 (필터 무관, 입력 불완전 항목 제외는 합계와 같은 규칙) */
    private BudgetDtos.Balance balance(Long projectId, List<Payment> all, LocalDate today, boolean amount) {
        var s = PaymentCalculator.summarize(all.stream().map(BudgetService::item).toList(), today);
        var pending = com.example.projtrack.wa.txn.WaTxnStatusCalculator.pending(waTxns.pendingRows(projectId).stream()
            .map(r -> new com.example.projtrack.wa.txn.WaTxnStatusCalculator.Pending(r.budgetLineId(), r.waStatus(),
                r.hasPayment(), r.amount()))
            .toList());
        BigDecimal remaining = s.plannedTotal().subtract(s.executedTotal());
        return new BudgetDtos.Balance(BudgetAmountMasker.million(remaining, amount),
            BudgetAmountMasker.million(pending.total(), amount), pending.count(),
            BudgetAmountMasker.million(remaining.subtract(pending.total()), amount));
    }

    public BudgetDtos.Payment get(Long projectId, Long paymentId) {
        accessChecker.checkRead(projectId);
        Payment p = load(projectId, paymentId);
        return toResponse(p, baseDate(projectId), LocalDate.now(clock), accessChecker.canViewBudgetAmount(projectId));
    }

    /** 상태 신호용 지연 건수 (금액이 아니므로 누구에게나) */
    public int delayedCount(Long projectId) {
        return (int) paymentRepo.countDelayed(projectId, LocalDate.now(clock));
    }

    // =========================================================================
    // 기준 이벤트
    // =========================================================================

    @Transactional
    public BudgetDtos.BaseEvent saveBaseEvent(Long projectId, BudgetDtos.BaseEventRequest req) {
        accessChecker.checkActivePm(projectId);
        BaseEvent e = baseEventRepo.findByProjectId(projectId).orElseGet(() -> {
            BaseEvent n = new BaseEvent();
            n.setProjectId(projectId);
            return n;
        });
        LocalDate before = e.getPlannedDate();
        LocalDate after = req.plannedDate();
        boolean dateChanged = !Objects.equals(before, after);
        if (dateChanged) {
            requireReason(req.reason(), "기준일을 바꾸려면 사유가 필요합니다.");
        }
        e.setName(req.name().strip());
        e.setMemo(blankToNull(req.memo()));
        e.setPlannedDate(after);
        baseEventRepo.save(e);

        if (dateChanged) {
            recorder.record(projectId, "BASE_EVENT_CHANGED",
                e.getName() + ": " + dateLabel(before) + " → " + dateLabel(after),
                Map.of("plannedDate", dateLabel(before)), Map.of("plannedDate", dateLabel(after)),
                req.reason().strip(), "BASE_EVENT", e.getBaseEventId());
        }
        return toResponse(e);
    }

    // =========================================================================
    // 집행 항목
    // =========================================================================

    @Transactional
    public BudgetDtos.Payment create(Long projectId, BudgetDtos.PaymentRequest req) {
        accessChecker.checkActivePm(projectId);
        validate(req);
        checkBudgetLine(projectId, req.budgetLineId());
        Payment p = new Payment();
        p.setProjectId(projectId);
        p.setSource("MANUAL");
        apply(req, p);
        paymentRepo.save(p);
        evidenceService.addDefaultsFor(projectId, "PAYMENT", p.getPaymentId());   // 정부사업: 기본 증빙 미제출로 (V-3)

        // 등록은 기록하지 않는다. 처음부터 실집행이 있으면 집행 사건으로 남긴다
        if (p.getActualDate() != null) {
            recordExecuted(p);
        }
        return toResponse(p, baseDate(projectId), LocalDate.now(clock), true);
    }

    @Transactional
    public BudgetDtos.Payment update(Long projectId, Long paymentId, BudgetDtos.PaymentRequest req) {
        accessChecker.checkActivePm(projectId);
        validate(req);
        checkBudgetLine(projectId, req.budgetLineId());
        Payment p = load(projectId, paymentId);
        if (WA.equals(p.getSource())
            && (!Objects.equals(p.getPlannedDate(), req.plannedDate()) || !sameAmount(p.getPlannedAmount(), req.plannedAmount())
                || !Objects.equals(p.getActualDate(), req.actualDate()) || !sameAmount(p.getActualAmount(), req.actualAmount())
                || !Objects.equals(p.getBudgetLineId(), req.budgetLineId()))) {
            throw new IllegalArgumentException("법인카드(WA) 집행 항목의 날짜·금액은 WA가 기준이라 고칠 수 없습니다. 비목은 법인카드 탭에서 바꾸세요.");
        }

        boolean planChanged = !Objects.equals(p.getPlannedDate(), req.plannedDate())
            || !sameAmount(p.getPlannedAmount(), req.plannedAmount());
        boolean wasPaid = p.getActualDate() != null;
        boolean nowPaid = req.actualDate() != null;
        boolean actualChanged = !Objects.equals(p.getActualDate(), req.actualDate())
            || !sameAmount(p.getActualAmount(), req.actualAmount());
        boolean executedNow = !wasPaid && nowPaid;
        boolean actualRevised = wasPaid && actualChanged;   // 실집행 수정·취소

        if (planChanged || actualRevised) {
            requireReason(req.reason(), "계획일·계획금액 변경이나 실집행 수정·취소에는 사유가 필요합니다.");
        }

        Map<String, Object> before = state(p);
        String oldName = p.getName();
        apply(req, p);
        paymentRepo.save(p);
        Map<String, Object> after = state(p);

        if (planChanged || actualRevised) {
            recorder.record(projectId, "PAYMENT_CHANGED", changeSummary(oldName, before, after, planChanged, actualRevised),
                before, after, req.reason().strip(), REF_PAYMENT, p.getPaymentId());
        }
        if (executedNow) {
            recordExecuted(p);
        }
        return toResponse(p, baseDate(projectId), LocalDate.now(clock), true);
    }

    @Transactional
    public void delete(Long projectId, Long paymentId, String reason) {
        accessChecker.checkActivePm(projectId);
        requireReason(reason, "삭제 사유가 필요합니다.");
        Payment p = load(projectId, paymentId);
        if (WA.equals(p.getSource())) {
            throw new IllegalArgumentException("법인카드(WA) 집행 항목은 지울 수 없습니다. 법인카드 탭에서 거래 연결을 해제하세요.");
        }
        Map<String, Object> before = state(p);
        collabCleanup.forTargets(REF_PAYMENT, List.of(p.getPaymentId()));
        evidenceService.deleteFor(REF_PAYMENT, List.of(p.getPaymentId()));
        paymentRepo.delete(p);
        recorder.record(projectId, "PAYMENT_DELETED", p.getName() + " " + label(p.getPayType()) + " 집행 항목 삭제",
            before, null, reason.strip(), REF_PAYMENT, p.getPaymentId());
    }

    // =========================================================================
    // 내부
    // =========================================================================

    private void recordExecuted(Payment p) {
        recorder.record(p.getProjectId(), "PAYMENT_EXECUTED",
            p.getName() + " " + label(p.getPayType()) + " 집행 (" + p.getActualDate() + ")",
            null, Map.of("actualDate", p.getActualDate().toString(),
                "actualAmount", p.getActualAmount().stripTrailingZeros().toPlainString()),
            null, REF_PAYMENT, p.getPaymentId());
    }

    private static String changeSummary(String name, Map<String, Object> before, Map<String, Object> after,
                                        boolean planChanged, boolean actualRevised) {
        List<String> parts = new ArrayList<>();
        if (planChanged) {
            if (!Objects.equals(before.get("plannedDate"), after.get("plannedDate"))) {
                parts.add("계획일 " + before.get("plannedDate") + " → " + after.get("plannedDate"));
            }
            if (!Objects.equals(before.get("plannedAmount"), after.get("plannedAmount"))) {
                parts.add("계획금액 변경");   // 금액은 요약에 넣지 않는다 (B-7)
            }
        }
        if (actualRevised) {
            parts.add(after.get("actualDate") == null ? "실집행 취소"
                : Objects.equals(before.get("actualDate"), after.get("actualDate")) ? "집행금액 변경"
                : "실집행일 " + before.get("actualDate") + " → " + after.get("actualDate"));
        }
        return name + ": " + String.join(", ", parts);
    }

    /** 타임라인 전·후 상태. 금액 키(plannedAmount·actualAmount)는 타임라인 API가 권한에 따라 지운다 */
    private static Map<String, Object> state(Payment p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("plannedDate", dateLabel(p.getPlannedDate()));
        m.put("plannedAmount", p.getPlannedAmount() == null ? null : p.getPlannedAmount().stripTrailingZeros().toPlainString());
        m.put("actualDate", p.getActualDate() == null ? null : p.getActualDate().toString());
        m.put("actualAmount", p.getActualAmount() == null ? null : p.getActualAmount().stripTrailingZeros().toPlainString());
        return m;
    }

    private static void validate(BudgetDtos.PaymentRequest req) {
        if ((req.actualDate() == null) != (req.actualAmount() == null)) {
            throw new IllegalArgumentException("실집행일과 집행금액은 함께 입력하거나 함께 비워야 합니다.");
        }
        String url = blankToNull(req.approvalDocUrl());
        if (url != null && !(url.startsWith("http://") || url.startsWith("https://"))) {
            throw new IllegalArgumentException("결재 문서 링크는 http 또는 https 주소만 쓸 수 있습니다.");
        }
    }

    private static void apply(BudgetDtos.PaymentRequest req, Payment p) {
        p.setName(req.name().strip());
        p.setPayType(req.payType());
        p.setExecutorType(blankToNull(req.executorType()));
        p.setPlannedDate(req.plannedDate());
        p.setPlannedAmount(req.plannedAmount());
        p.setActualDate(req.actualDate());
        p.setActualAmount(req.actualAmount());
        p.setCheckFlag(req.checkFlag());
        p.setApprovalDocNo(blankToNull(req.approvalDocNo()));
        p.setApprovalDocUrl(blankToNull(req.approvalDocUrl()));
        p.setMemo(blankToNull(req.memo()));
        p.setBudgetLineId(req.budgetLineId());
    }

    /** 비목은 이 사업 협약의 비목만 (다른 사업 비목·없는 비목은 400) */
    private void checkBudgetLine(Long projectId, Long lineId) {
        if (lineId == null) return;
        Long grantId = grantRepo.findByProjectId(projectId).map(g -> g.getGrantId()).orElse(null);
        boolean ok = grantId != null && lineRepo.findById(lineId).filter(l -> l.getGrantId().equals(grantId)).isPresent();
        if (!ok) {
            throw new IllegalArgumentException("이 사업 협약의 비목만 연결할 수 있습니다.");
        }
    }

    private boolean matches(Payment p, Filter f, LocalDate baseDate, LocalDate today) {
        if (f == null) return true;
        if (f.q() != null && !f.q().isBlank()
            && !p.getName().toLowerCase(Locale.ROOT).contains(f.q().strip().toLowerCase(Locale.ROOT))) {
            return false;
        }
        if (f.payType() != null && !f.payType().isBlank() && !f.payType().equals(p.getPayType())) return false;
        if (f.executor() != null && !f.executor().isBlank()) {
            String ex = p.getExecutorType() == null ? "NONE" : p.getExecutorType();
            if (!f.executor().equals(ex)) return false;
        }
        if (f.timing() != null && !f.timing().isBlank()
            && !f.timing().equals(PaymentCalculator.timing(p.getPlannedDate(), p.getActualDate(), baseDate).name())) {
            return false;
        }
        return f.status() == null || f.status().isBlank()
            || f.status().equals(PaymentCalculator.status(p.getPlannedDate(), p.getActualDate(), today).name());
    }

    private static Item item(Payment p) {
        return new Item(p.getPlannedDate(), p.getPlannedAmount(), p.getActualDate(), p.getActualAmount(),
            p.getExecutorType(), p.isCheckFlag());
    }

    private BudgetDtos.Payment toResponse(Payment p, LocalDate baseDate, LocalDate today, boolean amount) {
        return new BudgetDtos.Payment(p.getPaymentId(), p.getName(), p.getPayType(), p.getExecutorType(),
            p.getPlannedDate(),
            BudgetAmountMasker.won(p.getPlannedAmount(), amount), BudgetAmountMasker.million(p.getPlannedAmount(), amount),
            p.getActualDate(),
            BudgetAmountMasker.won(p.getActualAmount(), amount), BudgetAmountMasker.million(p.getActualAmount(), amount),
            PaymentCalculator.status(p.getPlannedDate(), p.getActualDate(), today).name(),
            PaymentCalculator.timing(p.getPlannedDate(), p.getActualDate(), baseDate).name(),
            p.isCheckFlag(), item(p).incomplete(),
            p.getApprovalDocNo(), p.getApprovalDocUrl(), p.getSource(), p.getMemo(), !amount, p.getBudgetLineId());
    }

    private static BudgetDtos.BaseEvent toResponse(BaseEvent e) {
        return e == null ? null : new BudgetDtos.BaseEvent(e.getBaseEventId(), e.getName(), e.getPlannedDate(), e.getMemo());
    }

    private LocalDate baseDate(Long projectId) {
        return baseEventRepo.findByProjectId(projectId).map(BaseEvent::getPlannedDate).orElse(null);
    }

    private Payment load(Long projectId, Long paymentId) {
        return paymentRepo.findById(paymentId)
            .filter(p -> p.getProjectId().equals(projectId))
            .orElseThrow(() -> new NoSuchElementException("Payment not found: " + paymentId));
    }

    private static boolean sameAmount(BigDecimal a, BigDecimal b) {
        if (a == null || b == null) return a == b;
        return a.compareTo(b) == 0;
    }

    private static void requireReason(String reason, String message) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException(message);
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static String dateLabel(LocalDate d) {
        return d == null ? "미정" : d.toString();
    }

    private static String label(String payType) {
        return PAY_TYPE_LABEL.getOrDefault(payType, payType);
    }
}
