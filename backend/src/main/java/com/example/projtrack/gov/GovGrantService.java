package com.example.projtrack.gov;

import com.example.projtrack.auth.BudgetAmountMasker;
import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.budget.PaymentCalculator;
import com.example.projtrack.budget.domain.Payment;
import com.example.projtrack.budget.repository.PaymentRepository;
import com.example.projtrack.gov.GovGrantCalculator.LineRow;
import com.example.projtrack.gov.domain.BudgetLine;
import com.example.projtrack.gov.domain.GovGrant;
import com.example.projtrack.gov.dto.GovDtos;
import com.example.projtrack.gov.repository.BudgetLineRepository;
import com.example.projtrack.gov.repository.GovGrantRepository;
import com.example.projtrack.evidence.EvidenceService;
import com.example.projtrack.history.HistoryRecorder;
import com.example.projtrack.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 정부사업 협약·비목 (design 4.6, slice-budget.md §D·§E). 정부사업(GOV)이 아니면 404.
 *
 * <ul>
 *   <li>조회: 사업 조회 권한. 금액은 {@code canViewBudgetAmount}만, 그 외에는 집행률·건수만</li>
 *   <li>협약 쓰기: 사업 관리 권한(활성 PM, PMO(기밀 제외)) — 사업 정보 관리 (D-2)</li>
 *   <li>비목 쓰기: 활성 PM만 (B-3과 같은 기준)</li>
 *   <li>이력: 기존 협약의 기간·금액 변경은 사유 필수 GRANT_CHANGED, 비목 예산 변경·삭제는 사유 필수 BUDGET_CHANGED.
 *       요약에는 금액을 넣지 않는다 (B-7)</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class GovGrantService {

    static final String REF_GRANT = "GRANT";
    static final String REF_LINE = "BUDGET_LINE";

    private final ProjectRepository projectRepo;
    private final GovGrantRepository grantRepo;
    private final BudgetLineRepository lineRepo;
    private final PaymentRepository paymentRepo;
    private final ProjectAccessChecker accessChecker;
    private final HistoryRecorder recorder;
    private final EvidenceService evidenceService;
    private final com.example.projtrack.wa.txn.WaTxnStore waTxns;

    // =========================================================================
    // 조회
    // =========================================================================

    public GovDtos.Overview overview(Long projectId) {
        accessChecker.checkRead(projectId);
        requireGov(projectId);
        boolean amount = accessChecker.canViewBudgetAmount(projectId);
        GovGrant g = grantRepo.findByProjectId(projectId).orElse(null);
        List<BudgetLine> lines = g == null ? List.of() : lineRepo.findByGrantIdOrderByLineIdAsc(g.getGrantId());

        List<GovGrantCalculator.Paid> paid = paymentRepo.findByProjectIdOrderByPlannedDateAscPaymentIdAsc(projectId)
            .stream().filter(p -> p.getActualDate() != null)
            .map(p -> new GovGrantCalculator.Paid(p.getBudgetLineId(), p.getActualAmount(), incomplete(p)))
            .toList();
        // 법인카드 집행 예정액 (매칭된 결재 전 거래, slice-wa.md §E)
        var pending = com.example.projtrack.wa.txn.WaTxnStatusCalculator.pending(waTxns.pendingRows(projectId).stream()
            .map(x -> new com.example.projtrack.wa.txn.WaTxnStatusCalculator.Pending(x.budgetLineId(), x.waStatus(),
                x.hasPayment(), x.amount()))
            .toList());
        var r = GovGrantCalculator.compute(
            lines.stream().map(l -> new GovGrantCalculator.Line(l.getLineId(), l.getBudget())).toList(),
            paid, pending.byLine(), g == null ? null : g.getGovAmount(), g == null ? null : g.getCompanyAmount());

        var evidence = evidenceService.missingSummary(projectId);
        Map<Long, Integer> missingByLine = evidence == null ? Map.of() : evidence.missingByLine();
        Map<Long, LineRow> rows = r.rows().stream().collect(Collectors.toMap(LineRow::lineId, Function.identity()));
        List<GovDtos.Line> lineDtos = lines.stream().map(l -> {
            LineRow row = rows.get(l.getLineId());
            return new GovDtos.Line(l.getLineId(), l.getName(),
                BudgetAmountMasker.won(l.getBudget(), amount), BudgetAmountMasker.million(l.getBudget(), amount),
                BudgetAmountMasker.million(row.executed(), amount), BudgetAmountMasker.million(row.remaining(), amount),
                row.rate(), row.paidCount(), missingByLine.getOrDefault(l.getLineId(), 0),
                BudgetAmountMasker.million(row.pending(), amount), BudgetAmountMasker.million(row.expectedRemaining(), amount));
        }).toList();

        return new GovDtos.Overview(toResponse(g, amount), lineDtos,
            BudgetAmountMasker.million(r.budgetTotal(), amount), BudgetAmountMasker.million(r.executedTotal(), amount),
            BudgetAmountMasker.million(r.remainingTotal(), amount), r.rate(),
            BudgetAmountMasker.million(r.pendingTotal(), amount), BudgetAmountMasker.million(r.expectedRemainingTotal(), amount),
            r.unlinkedCount(), r.excludedCount(), amount ? r.mismatch() : null,
            accessChecker.canManage(projectId), accessChecker.isActivePm(projectId), amount);
    }

    // =========================================================================
    // 협약
    // =========================================================================

    @Transactional
    public GovDtos.Grant saveGrant(Long projectId, GovDtos.GrantRequest req) {
        accessChecker.checkManage(projectId);
        requireGov(projectId);
        if (req.agreementStart() != null && req.agreementEnd() != null && req.agreementEnd().isBefore(req.agreementStart())) {
            throw new IllegalArgumentException("협약 종료일은 시작일 이후여야 합니다.");
        }
        Optional<GovGrant> existing = grantRepo.findByProjectId(projectId);
        GovGrant g = existing.orElseGet(() -> {
            GovGrant n = new GovGrant();
            n.setProjectId(projectId);
            return n;
        });

        List<String> changes = new ArrayList<>();
        if (existing.isPresent()) {
            if (!Objects.equals(g.getAgreementStart(), req.agreementStart())
                || !Objects.equals(g.getAgreementEnd(), req.agreementEnd())) {
                changes.add("기간 " + period(g.getAgreementStart(), g.getAgreementEnd())
                    + " → " + period(req.agreementStart(), req.agreementEnd()));
            }
            if (!sameAmount(g.getGovAmount(), req.govAmount())) changes.add("정부출연금 변경");
            if (!sameAmount(g.getCompanyAmount(), req.companyAmount())) changes.add("기업부담금 변경");
        }
        if (!changes.isEmpty()) {
            requireReason(req.reason(), "협약 기간·금액을 바꾸려면 사유가 필요합니다.");
        }

        Map<String, Object> before = state(g);
        g.setTaskNo(blankToNull(req.taskNo()));
        g.setAgency(blankToNull(req.agency()));
        g.setAgreementStart(req.agreementStart());
        g.setAgreementEnd(req.agreementEnd());
        g.setGovAmount(req.govAmount());
        g.setCompanyAmount(req.companyAmount());
        grantRepo.save(g);

        if (!changes.isEmpty()) {
            recorder.record(projectId, "GRANT_CHANGED", "협약 변경: " + String.join(", ", changes),
                before, state(g), req.reason().strip(), REF_GRANT, g.getGrantId());
        }
        return toResponse(g, true);
    }

    // =========================================================================
    // 비목
    // =========================================================================

    @Transactional
    public GovDtos.Line createLine(Long projectId, GovDtos.LineRequest req) {
        accessChecker.checkActivePm(projectId);
        requireGov(projectId);
        GovGrant g = grantRepo.findByProjectId(projectId)
            .orElseThrow(() -> new IllegalArgumentException("협약 정보를 먼저 등록하세요."));
        BudgetLine l = new BudgetLine();
        l.setGrantId(g.getGrantId());
        l.setName(req.name().strip());
        l.setBudget(req.budget());
        lineRepo.save(l);
        return lineResponse(l);
    }

    @Transactional
    public GovDtos.Line updateLine(Long projectId, Long lineId, GovDtos.LineRequest req) {
        accessChecker.checkActivePm(projectId);
        BudgetLine l = loadLine(projectId, lineId);
        boolean budgetChanged = !sameAmount(l.getBudget(), req.budget());
        if (budgetChanged) {
            requireReason(req.reason(), "비목 예산을 바꾸려면 사유가 필요합니다.");
        }
        Map<String, Object> before = Map.of("budget", plain(l.getBudget()));
        l.setName(req.name().strip());
        l.setBudget(req.budget());
        lineRepo.save(l);
        if (budgetChanged) {
            recorder.record(projectId, "BUDGET_CHANGED", "비목 " + l.getName() + ": 예산 변경",
                before, Map.of("budget", plain(l.getBudget())), req.reason().strip(), REF_LINE, l.getLineId());
        }
        return lineResponse(l);
    }

    /** 비목 삭제 (사유 필수). 연결된 집행 항목은 지우지 않고 "미연결"로 돌린다 */
    @Transactional
    public void deleteLine(Long projectId, Long lineId, String reason) {
        accessChecker.checkActivePm(projectId);
        requireReason(reason, "삭제 사유가 필요합니다.");
        BudgetLine l = loadLine(projectId, lineId);
        List<Payment> linked = paymentRepo.findByProjectIdOrderByPlannedDateAscPaymentIdAsc(projectId).stream()
            .filter(p -> lineId.equals(p.getBudgetLineId())).toList();
        linked.forEach(p -> p.setBudgetLineId(null));
        paymentRepo.saveAll(linked);
        lineRepo.delete(l);
        String suffix = linked.isEmpty() ? "" : " (연결된 집행 " + linked.size() + "건은 미연결)";
        recorder.record(projectId, "BUDGET_CHANGED", "비목 " + l.getName() + " 삭제" + suffix,
            Map.of("budget", plain(l.getBudget())), null, reason.strip(), REF_LINE, l.getLineId());
    }

    // =========================================================================
    // 내부
    // =========================================================================

    private void requireGov(Long projectId) {
        projectRepo.findById(projectId)
            .filter(p -> "GOV".equals(p.getType()))
            .orElseThrow(() -> new NoSuchElementException("정부사업이 아닙니다: " + projectId));
    }

    private BudgetLine loadLine(Long projectId, Long lineId) {
        requireGov(projectId);
        Long grantId = grantRepo.findByProjectId(projectId).map(GovGrant::getGrantId).orElse(null);
        return lineRepo.findById(lineId)
            .filter(l -> l.getGrantId().equals(grantId))
            .orElseThrow(() -> new NoSuchElementException("Budget line not found: " + lineId));
    }

    private static boolean incomplete(Payment p) {
        return new PaymentCalculator.Item(p.getPlannedDate(), p.getPlannedAmount(), p.getActualDate(),
            p.getActualAmount(), p.getExecutorType(), p.isCheckFlag()).incomplete();
    }

    /** 쓰기 응답: 쓰는 사람(PM·PMO)은 금액 권한이 있다 */
    private static GovDtos.Line lineResponse(BudgetLine l) {
        return new GovDtos.Line(l.getLineId(), l.getName(), l.getBudget(), BudgetAmountMasker.million(l.getBudget(), true),
            null, null, null, 0, 0, null, null);
    }

    private static GovDtos.Grant toResponse(GovGrant g, boolean amount) {
        if (g == null) return null;
        BigDecimal total = g.getGovAmount() == null && g.getCompanyAmount() == null ? null
            : nz(g.getGovAmount()).add(nz(g.getCompanyAmount()));
        return new GovDtos.Grant(g.getGrantId(), g.getTaskNo(), g.getAgency(), g.getAgreementStart(), g.getAgreementEnd(),
            BudgetAmountMasker.won(g.getGovAmount(), amount), BudgetAmountMasker.million(g.getGovAmount(), amount),
            BudgetAmountMasker.won(g.getCompanyAmount(), amount), BudgetAmountMasker.million(g.getCompanyAmount(), amount),
            BudgetAmountMasker.million(total, amount));
    }

    /** 타임라인 전·후 상태. 금액 키(govAmount·companyAmount)는 타임라인 API가 권한에 따라 지운다 */
    private static Map<String, Object> state(GovGrant g) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("agreementStart", g.getAgreementStart() == null ? null : g.getAgreementStart().toString());
        m.put("agreementEnd", g.getAgreementEnd() == null ? null : g.getAgreementEnd().toString());
        m.put("govAmount", plain(g.getGovAmount()));
        m.put("companyAmount", plain(g.getCompanyAmount()));
        return m;
    }

    private static String period(LocalDate start, LocalDate end) {
        return (start == null ? "미정" : start.toString()) + "~" + (end == null ? "미정" : end.toString());
    }

    private static String plain(BigDecimal v) {
        return v == null ? null : v.stripTrailingZeros().toPlainString();
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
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
}
