package com.example.projtrack.wa.txn;

import com.example.projtrack.budget.domain.Payment;
import com.example.projtrack.budget.repository.PaymentRepository;
import com.example.projtrack.collab.CollabCleanup;
import com.example.projtrack.evidence.EvidenceService;
import com.example.projtrack.history.HistoryRecorder;
import com.example.projtrack.notify.NotificationService;
import com.example.projtrack.project.repository.ProjectMemberRepository;
import com.example.projtrack.project.repository.ProjectRepository;
import com.example.projtrack.wa.WaGuard;
import com.example.projtrack.wa.txn.WaTxnStatusCalculator.Action;
import com.example.projtrack.wa.txn.WaTxnStatusCalculator.Snapshot;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 법인카드 거래 ↔ 집행 항목 (slice-wa.md §E, WA-b). 집행 항목 1건 = 거래 1건, {@code source = WA}.
 *
 * <ul>
 *   <li>매칭 + 결재완료 → 집행 항목 생성 (구분 기타, 자사, 계획 = 실집행 = 사용일·금액). 타임라인 {@code PAYMENT_EXECUTED}(자동)</li>
 *   <li>결재완료 거래의 금액·사용일이 WA에서 바뀜 → 집행 항목을 고친다. {@code PAYMENT_CHANGED}(자동)</li>
 *   <li>집행 항목이 생긴 뒤 결재완료가 아니게 됨 → 지우지 않고 입력 확인을 켜서 합계에서 뺀다. {@code PAYMENT_CHANGED} + PM 알림
 *       {@code WA_TXN_CHANGED} (결정 C-24)</li>
 *   <li>기밀·보관 사업은 건드리지 않는다 (기밀은 매칭도 없다, 보관은 읽기 전용)</li>
 *   <li>요약·알림에는 금액을 넣지 않는다 (B-7). 금액은 전·후 상태에만</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WaPaymentLinker {

    static final String REF_PAYMENT = "PAYMENT";
    private static final Map<String, String> STATUS_LABEL = Map.of(
        "PENDING", "결재 전으로 되돌림", "REJECTED", "반려", "CANCELED", "취소");

    private final WaTxnStore store;
    private final WaGuard guard;
    private final PaymentRepository payments;
    private final HistoryRecorder recorder;
    private final NotificationService notifications;
    private final ProjectMemberRepository members;
    private final ProjectRepository projects;
    private final CollabCleanup collabCleanup;
    private final EvidenceService evidence;
    private final Clock clock;

    /** 거래 상태에 맞게 집행 항목을 만들거나 고친다. 호출자 트랜잭션이 없으면 새로 연다 */
    @Transactional
    public Action reconcile(Long txnId) {
        WaTxnStore.Row r = store.lock(txnId).orElse(null);
        if (r == null || !r.matched()) return Action.NONE;
        WaGuard.ProjectState s = guard.state(r.projectId());
        if (s.secret() || s.archived()) return Action.NONE;

        Payment p = r.paymentId() == null ? null : payments.findById(r.paymentId()).orElse(null);
        Action action = WaTxnStatusCalculator.action(new Snapshot(true, r.wa().waStatus(), r.wa().amount(), r.wa().usedOn(),
            p != null, p == null ? null : p.getActualAmount(), p == null ? null : p.getActualDate(), p != null && p.isCheckFlag()));
        switch (action) {
            case CREATE -> create(r);
            case UPDATE -> update(r, p);
            case FLAG -> flag(r, p);
            case NONE -> { }
        }
        return action;
    }

    /** 매칭 해제: 집행 항목을 지운다 (사유는 호출자가 검사). 댓글·첨부·증빙 연결도 정리 */
    void deletePayment(WaTxnStore.Row r, String reason) {
        Payment p = r.paymentId() == null ? null : payments.findById(r.paymentId()).orElse(null);
        if (p == null) return;
        Map<String, Object> before = state(p);
        collabCleanup.forTargets(REF_PAYMENT, List.of(p.getPaymentId()));
        evidence.deleteFor(REF_PAYMENT, List.of(p.getPaymentId()));
        store.setPayment(r.txnId(), null);
        payments.delete(p);
        payments.flush();
        recorder.record(p.getProjectId(), "PAYMENT_DELETED", p.getName() + " 기타 집행 항목 삭제",
            before, null, reason, REF_PAYMENT, p.getPaymentId());
    }

    private void create(WaTxnStore.Row r) {
        var wa = r.wa();
        Payment p = new Payment();
        p.setProjectId(r.projectId());
        p.setBudgetLineId(r.budgetLineId());
        p.setName(cut(wa.merchant() + " (카드 " + wa.last4() + ")", 300));
        p.setPayType("OTHER");
        p.setExecutorType("OWN");   // 합계 제외 규칙(주체 미지정)에 걸리지 않게 (§E)
        p.setPlannedDate(wa.usedOn());
        p.setPlannedAmount(wa.amount());
        p.setActualDate(wa.usedOn());
        p.setActualAmount(wa.amount());
        p.setApprovalDocNo(wa.waDocNo() == null ? null : cut(wa.waDocNo(), 100));
        p.setSource("WA");
        payments.saveAndFlush(p);
        store.setPayment(r.txnId(), p.getPaymentId());
        // 증빙: 세금계산서 등 기본 증빙은 카드 결제에 맞지 않아 넣지 않고, 증적 결재 문서만 넣는다 (결정 C-7·C-32)
        evidence.addWaEvidenceFor(r.projectId(), p.getPaymentId());
        recorder.recordAuto(r.projectId(), "PAYMENT_EXECUTED", p.getName() + " 기타 집행 (" + p.getActualDate() + ")",
            null, Map.of("actualDate", p.getActualDate().toString(), "actualAmount", plain(p.getActualAmount())),
            "법인카드 결재완료 (WA)", REF_PAYMENT, p.getPaymentId());
    }

    private void update(WaTxnStore.Row r, Payment p) {
        Map<String, Object> before = state(p);
        p.setPlannedDate(r.wa().usedOn());
        p.setPlannedAmount(r.wa().amount());
        p.setActualDate(r.wa().usedOn());
        p.setActualAmount(r.wa().amount());
        payments.saveAndFlush(p);
        recorder.recordAuto(r.projectId(), "PAYMENT_CHANGED", p.getName() + ": WA 사용일·금액 변경", before, state(p),
            "WA 값 변경", REF_PAYMENT, p.getPaymentId());
    }

    private void flag(WaTxnStore.Row r, Payment p) {
        Map<String, Object> before = state(p);
        p.setCheckFlag(true);
        payments.saveAndFlush(p);
        String what = STATUS_LABEL.getOrDefault(r.wa().waStatus(), r.wa().waStatus());
        Map<String, Object> after = state(p);
        after.put("waStatus", r.wa().waStatus());
        recorder.recordAuto(r.projectId(), "PAYMENT_CHANGED", p.getName() + ": WA 결재 " + what + ", 입력 확인 필요",
            before, after, "WA 상태 변경", REF_PAYMENT, p.getPaymentId());

        LocalDate today = LocalDate.now(clock);
        List<Long> pms = members.findActiveByProjectAndRole(r.projectId(), "PM", today).stream()
            .map(m -> m.getUserId()).distinct().toList();
        if (pms.isEmpty()) return;
        String projectName = projects.findById(r.projectId()).map(x -> x.getName()).orElse("");
        notifications.send(pms, r.projectId(), "WA_TXN_CHANGED",
            "'" + projectName + "' 법인카드 거래의 WA 결재가 " + what + "되어 집행 항목을 합계에서 뺐습니다: "
                + r.wa().merchant() + " (카드 " + r.wa().last4() + ", " + r.wa().usedOn() + "). 확인해 주세요.");
        log.info("WA 결재 변경으로 집행 항목 입력 확인: 사업 {}, 집행 항목 {}", r.projectId(), p.getPaymentId());
    }

    private static Map<String, Object> state(Payment p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("plannedDate", p.getPlannedDate() == null ? null : p.getPlannedDate().toString());
        m.put("plannedAmount", p.getPlannedAmount() == null ? null : plain(p.getPlannedAmount()));
        m.put("actualDate", p.getActualDate() == null ? null : p.getActualDate().toString());
        m.put("actualAmount", p.getActualAmount() == null ? null : plain(p.getActualAmount()));
        m.put("checkFlag", p.isCheckFlag());
        return m;
    }

    private static String plain(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
