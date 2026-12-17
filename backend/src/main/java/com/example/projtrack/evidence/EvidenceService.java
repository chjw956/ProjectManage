package com.example.projtrack.evidence;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.audit.AuditRecorder;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.policy.UserContext;
import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.budget.domain.Payment;
import com.example.projtrack.budget.repository.PaymentRepository;
import com.example.projtrack.collab.AttachmentChangedEvent;
import com.example.projtrack.collab.CollabCleanup;
import com.example.projtrack.collab.domain.DocumentLink;
import com.example.projtrack.collab.repository.DocumentLinkRepository;
import com.example.projtrack.collab.repository.DocumentRefRepository;
import com.example.projtrack.evidence.domain.EvidenceItem;
import com.example.projtrack.evidence.domain.EvidenceType;
import com.example.projtrack.evidence.dto.EvidenceDtos;
import com.example.projtrack.evidence.repository.EvidenceItemRepository;
import com.example.projtrack.evidence.repository.EvidenceTypeRepository;
import com.example.projtrack.gov.domain.BudgetLine;
import com.example.projtrack.gov.domain.GovGrant;
import com.example.projtrack.gov.domain.Obligation;
import com.example.projtrack.gov.repository.BudgetLineRepository;
import com.example.projtrack.gov.repository.GovGrantRepository;
import com.example.projtrack.gov.repository.ObligationRepository;
import com.example.projtrack.history.HistoryRecorder;
import com.example.projtrack.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 증빙 체크리스트 (design 4.16, slice-evidence.md §D·§E·§F). 정부사업만, 그 외 404.
 *
 * <p>상태 흐름 (결정 V-7):</p>
 * <table>
 *   <tr><th>이동</th><th>누가</th><th>조건</th><th>기록</th></tr>
 *   <tr><td>미제출 → 제출</td><td>쓰기(PM·참여자)</td><td>파일 1개 이상 (파일을 붙이면 자동)</td><td>없음</td></tr>
 *   <tr><td>제출 → 미제출</td><td>쓰기</td><td>(파일을 모두 떼면 자동)</td><td>없음</td></tr>
 *   <tr><td>제출 → 확인완료</td><td>PM·PMO(기밀 제외)</td><td></td><td>EVIDENCE_CONFIRMED</td></tr>
 *   <tr><td>확인완료 → 제출</td><td>PM·PMO</td><td>사유</td><td>EVIDENCE_CHANGED</td></tr>
 *   <tr><td>미제출·제출 → 해당없음</td><td>PM</td><td>사유</td><td>EVIDENCE_CHANGED</td></tr>
 *   <tr><td>해당없음 → 미제출</td><td>PM</td><td></td><td>없음</td></tr>
 * </table>
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class EvidenceService {

    static final String REF = "EVIDENCE";
    private static final Map<String, String> PAY_TYPE = Map.of(
        "ADVANCE", "선금", "INTERIM", "중도금", "FINAL", "잔금", "OTHER", "기타");
    private static final Map<String, String> STATUS_LABEL = Map.of(
        "MISSING", "미제출", "SUBMITTED", "제출", "CONFIRMED", "확인완료", "NOT_APPLICABLE", "해당없음");

    private final EvidenceItemRepository itemRepo;
    private final EvidenceTypeRepository typeRepo;
    private final ProjectRepository projectRepo;
    private final PaymentRepository paymentRepo;
    private final GovGrantRepository grantRepo;
    private final ObligationRepository obligationRepo;
    private final BudgetLineRepository lineRepo;
    private final AppUserRepository userRepo;
    private final DocumentRefRepository refRepo;
    private final DocumentLinkRepository linkRepo;
    private final ProjectAccessChecker accessChecker;
    private final HistoryRecorder recorder;
    private final AuditRecorder auditRecorder;
    private final CollabCleanup collabCleanup;
    private final Clock clock;

    // =========================================================================
    // 조회
    // =========================================================================

    /** 증빙 탭(대상 미지정) 또는 대상 1건의 체크리스트. 요약·비목별 누락은 돌려주는 항목 기준 */
    public EvidenceDtos.Overview overview(Long projectId, String targetType, Long targetId) {
        accessChecker.checkRead(projectId);
        requireGov(projectId);
        Context ctx = context(projectId);
        if (targetType != null) {
            if (targetId == null) throw new IllegalArgumentException("targetId가 필요합니다.");
            ctx.requireTarget(targetType, targetId);
        }
        List<EvidenceItem> items = itemRepo.findByProjectIdOrderByEvidenceItemIdAsc(projectId).stream()
            .filter(i -> targetType == null || (i.getTargetType().equals(targetType) && i.getTargetId().equals(targetId)))
            .sorted(ctx.order())
            .toList();
        Map<Long, Integer> files = fileCounts(items);
        Map<Long, String> confirmers = userRepo.findAllById(items.stream().map(EvidenceItem::getConfirmedBy)
                .filter(Objects::nonNull).distinct().toList()).stream()
            .collect(Collectors.toMap(AppUser::getUserId, AppUser::getDisplayName));

        List<EvidenceDtos.Item> rows = items.stream().map(i -> ctx.toItem(i, files, confirmers)).toList();
        var s = EvidenceCalculator.summarize(rows.stream()
            .map(r -> new EvidenceCalculator.Fact(r.targetType(), r.budgetLineId(), r.status(), r.missing())).toList());
        List<EvidenceDtos.LineMissing> byLine = new ArrayList<>();
        ctx.lines.values().forEach(l -> {
            Integer n = s.missingByLine().get(l.getLineId());
            if (n != null) byLine.add(new EvidenceDtos.LineMissing(l.getLineId(), l.getName(), n));
        });
        if (s.missingByLine().containsKey(null)) {
            byLine.add(new EvidenceDtos.LineMissing(null, "미연결", s.missingByLine().get(null)));
        }
        return new EvidenceDtos.Overview(rows,
            new EvidenceDtos.Summary(s.total(), s.missing(), s.submitted(), s.confirmed(), s.notApplicable(), s.obligationMissing()),
            byLine, accessChecker.isActivePm(projectId), accessChecker.canWrite(projectId),
            accessChecker.canManage(projectId), accessChecker.canViewBudgetAmount(projectId));
    }

    /** 대시보드·비목 표용 누락 집계 (권한 검사 없음 — 호출자가 이미 사업 조회 권한을 확인했다). 정부사업이 아니면 null */
    public EvidenceCalculator.Summary missingSummary(Long projectId) {
        if (!projectRepo.findById(projectId).map(p -> "GOV".equals(p.getType())).orElse(false)) return null;
        Context ctx = context(projectId);
        return EvidenceCalculator.summarize(itemRepo.findByProjectIdOrderByEvidenceItemIdAsc(projectId).stream()
            .map(i -> new EvidenceCalculator.Fact(i.getTargetType(), ctx.lineIdOf(i), i.getStatus(), ctx.missing(i)))
            .toList());
    }

    // =========================================================================
    // 체크리스트 구성 (활성 PM)
    // =========================================================================

    @Transactional
    public EvidenceDtos.Item add(Long projectId, EvidenceDtos.AddRequest req) {
        accessChecker.checkActivePm(projectId);
        requireGov(projectId);
        Context ctx = context(projectId);
        ctx.requireTarget(req.targetType(), req.targetId());
        EvidenceType type = typeRepo.findById(req.evidenceTypeId()).filter(EvidenceType::isActive)
            .orElseThrow(() -> new IllegalArgumentException("사용 중인 증빙 유형이 아닙니다."));
        if (itemRepo.existsByTargetTypeAndTargetIdAndEvidenceTypeId(req.targetType(), req.targetId(), type.getEvidenceTypeId())) {
            throw new IllegalArgumentException("이미 체크리스트에 있는 증빙입니다: " + type.getName());
        }
        EvidenceItem i = newItem(projectId, req.targetType(), req.targetId(), type.getEvidenceTypeId());
        itemRepo.save(i);
        return ctx.toItem(i, Map.of(), Map.of());
    }

    /** 기본 증빙 넣기 (V-3: 기존 집행 항목·의무 일정용). 이미 있는 유형은 건너뛴다 */
    @Transactional
    public EvidenceDtos.DefaultsResult addDefaults(Long projectId, EvidenceDtos.DefaultsRequest req) {
        accessChecker.checkActivePm(projectId);
        requireGov(projectId);
        Context ctx = context(projectId);
        String type = req == null ? null : req.targetType();
        Long id = req == null ? null : req.targetId();
        int added = 0;
        if (type != null) {
            if (id == null) throw new IllegalArgumentException("targetId가 필요합니다.");
            ctx.requireTarget(type, id);
            added = addDefaultsInternal(projectId, type, id);
        } else {
            for (Long pid : ctx.payments.keySet()) added += addDefaultsInternal(projectId, "PAYMENT", pid);
            for (Long oid : ctx.obligations.keySet()) added += addDefaultsInternal(projectId, "OBLIGATION", oid);
        }
        return new EvidenceDtos.DefaultsResult(added);
    }

    /** 체크리스트에서 뺀다. 확인완료는 먼저 되돌려야 한다. 파일 연결도 정리 */
    @Transactional
    public void remove(Long projectId, Long itemId) {
        accessChecker.checkActivePm(projectId);
        EvidenceItem i = load(projectId, itemId);
        if ("CONFIRMED".equals(i.getStatus())) {
            throw new IllegalArgumentException("확인완료된 증빙은 확인을 취소한 뒤 뺄 수 있습니다.");
        }
        collabCleanup.forTargets(REF, List.of(i.getEvidenceItemId()));
        itemRepo.delete(i);
    }

    // =========================================================================
    // 상태
    // =========================================================================

    @Transactional
    public EvidenceDtos.Item changeStatus(Long projectId, Long itemId, EvidenceDtos.StatusRequest req) {
        EvidenceItem i = loadForRead(projectId, itemId);
        String from = i.getStatus();
        String to = req.status();
        if (from.equals(to)) return view(projectId, i);
        String reason = req.reason() == null || req.reason().isBlank() ? null : req.reason().strip();

        Context ctx = context(projectId);
        String label = ctx.targetName(i) + ": " + ctx.typeName(i);
        switch (from + ">" + to) {
            case "MISSING>SUBMITTED" -> {
                accessChecker.checkWrite(projectId);
                if (fileCount(i) == 0) throw new IllegalArgumentException("증빙 파일을 1개 이상 붙인 뒤 제출하세요.");
            }
            case "SUBMITTED>MISSING" -> accessChecker.checkWrite(projectId);
            case "SUBMITTED>CONFIRMED" -> {
                accessChecker.checkManage(projectId);
                i.setConfirmedBy(accessChecker.requireActiveUser().userId());
                i.setConfirmedAt(OffsetDateTime.now(clock));
                recorder.record(projectId, "EVIDENCE_CONFIRMED", label + " 확인", null, null, null, REF, i.getEvidenceItemId());
            }
            case "CONFIRMED>SUBMITTED" -> {
                accessChecker.checkManage(projectId);
                requireReason(reason, "확인을 취소하려면 사유가 필요합니다.");
                i.setConfirmedBy(null);
                i.setConfirmedAt(null);
                recorder.record(projectId, "EVIDENCE_CHANGED", label + " 확인 취소",
                    Map.of("status", from), Map.of("status", to), reason, REF, i.getEvidenceItemId());
            }
            case "MISSING>NOT_APPLICABLE", "SUBMITTED>NOT_APPLICABLE" -> {
                accessChecker.checkActivePm(projectId);
                requireReason(reason, "해당없음으로 바꾸려면 사유가 필요합니다.");
                i.setNaReason(reason);
                recorder.record(projectId, "EVIDENCE_CHANGED", label + " 해당없음",
                    Map.of("status", from), Map.of("status", to), reason, REF, i.getEvidenceItemId());
            }
            case "NOT_APPLICABLE>MISSING" -> {
                accessChecker.checkActivePm(projectId);
                i.setNaReason(null);
            }
            default -> throw new IllegalArgumentException(
                STATUS_LABEL.get(from) + "에서 " + STATUS_LABEL.getOrDefault(to, to) + "(으)로 바로 바꿀 수 없습니다.");
        }
        i.setStatus(to);
        itemRepo.save(i);
        return view(projectId, i);
    }

    /** 파일을 붙이면 미제출 → 제출, 모두 떼면 제출 → 미제출. 확인완료 증빙의 마지막 파일은 뗄 수 없다 */
    @EventListener
    @Transactional
    public void onAttachmentChanged(AttachmentChangedEvent e) {
        if (!REF.equals(e.targetType())) return;
        EvidenceItem i = itemRepo.findById(e.targetId()).orElse(null);
        if (i == null) return;
        int files = fileCount(i);
        if (e.added() && "MISSING".equals(i.getStatus())) {
            i.setStatus("SUBMITTED");
        } else if (!e.added() && files == 0) {
            if ("CONFIRMED".equals(i.getStatus())) {
                throw new IllegalArgumentException("확인완료된 증빙의 마지막 파일은 뗄 수 없습니다. 확인을 먼저 취소하세요.");
            }
            if ("SUBMITTED".equals(i.getStatus())) i.setStatus("MISSING");
        }
        itemRepo.save(i);
    }

    // =========================================================================
    // 대상 연동 (호출자가 권한을 확인한 뒤 같은 트랜잭션에서 부른다)
    // =========================================================================

    /** 집행 항목·의무 일정 등록 시 기본 유형을 미제출로 추가 (정부사업만) */
    @Transactional
    public void addDefaultsFor(Long projectId, String targetType, Long targetId) {
        if (!projectRepo.findById(projectId).map(p -> "GOV".equals(p.getType())).orElse(false)) return;
        addDefaultsInternal(projectId, targetType, targetId);
    }

    /** 사업 템플릿 적용: 기본 유형 + 템플릿이 정한 추가 유형(사용 중인 것만)을 미제출로 넣는다 (slice-admin.md A-7) */
    @Transactional
    public void addTypesFor(Long projectId, String targetType, Long targetId, Collection<Long> extraTypeIds) {
        addDefaultsFor(projectId, targetType, targetId);
        if (extraTypeIds == null || extraTypeIds.isEmpty()) return;
        for (EvidenceType t : typeRepo.findAllById(extraTypeIds)) {
            if (!t.isActive()) continue;
            if (itemRepo.existsByTargetTypeAndTargetIdAndEvidenceTypeId(targetType, targetId, t.getEvidenceTypeId())) continue;
            itemRepo.save(newItem(projectId, targetType, targetId, t.getEvidenceTypeId()));
        }
    }

    /** WA 법인카드 증적 결재 문서 증빙 코드 (slice-wa.md 결정 C-7·C-32) */
    public static final String WA_EVIDENCE_DOC = "WA_EVIDENCE_DOC";

    /** 정부사업 WA 집행 항목: 증적 결재 문서 증빙을 미제출로 넣는다 (사용 중일 때만, C-32) */
    @Transactional
    public void addWaEvidenceFor(Long projectId, Long paymentId) {
        if (!projectRepo.findById(projectId).map(p -> "GOV".equals(p.getType())).orElse(false)) return;
        typeRepo.findByCode(WA_EVIDENCE_DOC).filter(EvidenceType::isActive).ifPresent(t -> {
            if (!itemRepo.existsByTargetTypeAndTargetIdAndEvidenceTypeId("PAYMENT", paymentId, t.getEvidenceTypeId())) {
                itemRepo.save(newItem(projectId, "PAYMENT", paymentId, t.getEvidenceTypeId()));
            }
        });
    }

    /**
     * 증적 기안이 올라가면 미제출 → 제출, 반려되면 제출 → 미제출 (C-32). 파일이 없어도 시스템이 바꾼다
     * (기안 문서 URL이 없어 붙일 파일이 없다). 확인완료·해당없음은 건드리지 않는다. 호출자가 권한을 확인한다.
     */
    @Transactional
    public void setWaEvidenceSubmitted(Collection<Long> paymentIds, boolean submitted) {
        if (paymentIds.isEmpty()) return;
        Long typeId = typeRepo.findByCode(WA_EVIDENCE_DOC).map(EvidenceType::getEvidenceTypeId).orElse(null);
        if (typeId == null) return;
        String from = submitted ? "MISSING" : "SUBMITTED";
        String to = submitted ? "SUBMITTED" : "MISSING";
        for (EvidenceItem i : itemRepo.findByTargetTypeAndTargetIdInOrderByEvidenceItemIdAsc("PAYMENT", paymentIds)) {
            if (!typeId.equals(i.getEvidenceTypeId()) || !from.equals(i.getStatus())) continue;
            if (!submitted && fileCount(i) > 0) continue;   // 사람이 파일을 붙여 제출한 것은 그대로 둔다
            i.setStatus(to);
            itemRepo.saveAndFlush(i);   // 기안 쪽은 JDBC로 읽으므로 바로 반영
        }
    }

    /** 대상을 지우면 증빙 항목과 파일 연결도 지운다 */
    @Transactional
    public void deleteFor(String targetType, Collection<Long> targetIds) {
        List<EvidenceItem> items = itemRepo.findByTargetTypeAndTargetIdInOrderByEvidenceItemIdAsc(targetType, targetIds);
        if (items.isEmpty()) return;
        collabCleanup.forTargets(REF, items.stream().map(EvidenceItem::getEvidenceItemId).toList());
        itemRepo.deleteAll(items);
    }

    // =========================================================================
    // 정산용 내보내기 (V-6: CSV, UTF-8 BOM)
    // =========================================================================

    /** 예산 금액 권한이 있는 사람만 (금액이 들어간다). 누가 내려받았는지 감사 로그 EXPORT */
    public byte[] exportCsv(Long projectId) {
        accessChecker.checkRead(projectId);
        requireGov(projectId);
        if (!accessChecker.canViewBudgetAmount(projectId)) {
            throw new AccessDeniedException("정산용 증빙 리스트는 예산 금액을 볼 수 있는 사람만 내려받을 수 있습니다.");
        }
        EvidenceDtos.Overview o = overview(projectId, null, null);
        Context ctx = context(projectId);
        Map<Long, List<String>> locations = new HashMap<>();
        for (EvidenceDtos.Item i : o.items()) {
            if (i.fileCount() > 0) {
                locations.put(i.evidenceItemId(), linkRepo.findAttached(REF, i.evidenceItemId()).stream()
                    .map(DocumentLink::getOriginalUrl).toList());
            }
        }

        StringBuilder sb = new StringBuilder("﻿");
        row(sb, "대상", "비목", "항목명", "구분", "실집행일·기한", "집행금액(원)", "증빙 유형", "상태", "누락", "해당없음 사유",
            "확인자", "확인일", "파일 위치");
        for (EvidenceDtos.Item i : o.items()) {
            boolean pay = "PAYMENT".equals(i.targetType());
            Payment p = pay ? ctx.payments.get(i.targetId()) : null;
            row(sb,
                pay ? "집행" : "의무 일정",
                i.budgetLineName(),
                i.targetName(),
                pay ? PAY_TYPE.getOrDefault(p.getPayType(), p.getPayType()) : com.example.projtrack.gov.ObligationService.label(ctx.obligations.get(i.targetId()).getType()),
                str(pay ? p.getActualDate() : i.targetDate()),
                pay && p.getActualAmount() != null ? p.getActualAmount().toPlainString() : null,
                i.typeName(),
                STATUS_LABEL.getOrDefault(i.status(), i.status()),
                i.missing() ? "누락" : null,
                i.naReason(),
                i.confirmedByName(),
                i.confirmedAt() == null ? null : i.confirmedAt().toLocalDate().toString(),
                String.join("\n", locations.getOrDefault(i.evidenceItemId(), List.of())));
        }
        UserContext me = accessChecker.requireActiveUser();
        auditRecorder.event(me.userId(), me.username(), "EXPORT", projectId,
            Map.of("export", "evidence-csv", "rows", o.items().size()));
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    // =========================================================================
    // 내부
    // =========================================================================

    private int addDefaultsInternal(Long projectId, String targetType, Long targetId) {
        int added = 0;
        for (EvidenceType t : typeRepo.findByActiveTrueAndDefaultTargetOrderBySortOrderAscEvidenceTypeIdAsc(targetType)) {
            if (itemRepo.existsByTargetTypeAndTargetIdAndEvidenceTypeId(targetType, targetId, t.getEvidenceTypeId())) continue;
            itemRepo.save(newItem(projectId, targetType, targetId, t.getEvidenceTypeId()));
            added++;
        }
        return added;
    }

    private static EvidenceItem newItem(Long projectId, String targetType, Long targetId, Long typeId) {
        EvidenceItem i = new EvidenceItem();
        i.setProjectId(projectId);
        i.setTargetType(targetType);
        i.setTargetId(targetId);
        i.setEvidenceTypeId(typeId);
        i.setStatus("MISSING");
        return i;
    }

    private EvidenceDtos.Item view(Long projectId, EvidenceItem i) {
        Context ctx = context(projectId);
        Map<Long, String> confirmers = i.getConfirmedBy() == null ? Map.of()
            : userRepo.findById(i.getConfirmedBy()).map(u -> Map.of(u.getUserId(), u.getDisplayName())).orElse(Map.of());
        return ctx.toItem(i, Map.of(i.getEvidenceItemId(), fileCount(i)), confirmers);
    }

    private void requireGov(Long projectId) {
        projectRepo.findById(projectId)
            .filter(p -> "GOV".equals(p.getType()))
            .orElseThrow(() -> new NoSuchElementException("정부사업이 아닙니다: " + projectId));
    }

    /** 권한 검사 없이 사업 일치만 (상태 변경은 이동에 따라 권한이 다르다). 조회 권한은 먼저 확인 */
    private EvidenceItem loadForRead(Long projectId, Long itemId) {
        accessChecker.checkRead(projectId);
        return load(projectId, itemId);
    }

    private EvidenceItem load(Long projectId, Long itemId) {
        requireGov(projectId);
        return itemRepo.findById(itemId)
            .filter(i -> i.getProjectId().equals(projectId))
            .orElseThrow(() -> new NoSuchElementException("Evidence item not found: " + itemId));
    }

    private int fileCount(EvidenceItem i) {
        return fileCounts(List.of(i)).getOrDefault(i.getEvidenceItemId(), 0);
    }

    private Map<Long, Integer> fileCounts(List<EvidenceItem> items) {
        if (items.isEmpty()) return Map.of();
        Map<Long, Integer> m = new HashMap<>();
        for (Object[] r : refRepo.countByTargets(REF, items.stream().map(EvidenceItem::getEvidenceItemId).toList())) {
            m.put(((Number) r[0]).longValue(), ((Number) r[1]).intValue());
        }
        return m;
    }

    private static void requireReason(String reason, String message) {
        if (reason == null) throw new IllegalArgumentException(message);
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }

    /** CSV 한 줄. 쉼표·따옴표·줄바꿈은 따옴표로 감싸고, =·+·-·@로 시작하는 값은 엑셀 수식으로 해석되지 않게 '를 붙인다 */
    private static void row(StringBuilder sb, String... cells) {
        for (int k = 0; k < cells.length; k++) {
            if (k > 0) sb.append(',');
            String c = cells[k] == null ? "" : cells[k];
            if (!c.isEmpty() && "=+-@\t\r".indexOf(c.charAt(0)) >= 0) c = "'" + c;
            if (c.contains(",") || c.contains("\"") || c.contains("\n") || c.contains("\r")) {
                c = "\"" + c.replace("\"", "\"\"") + "\"";
            }
            sb.append(c);
        }
        sb.append("\r\n");
    }

    /** 사업 한 건의 대상·유형·비목을 한 번에 읽어 둔다 */
    private Context context(Long projectId) {
        Map<Long, Payment> payments = paymentRepo.findByProjectIdOrderByPlannedDateAscPaymentIdAsc(projectId).stream()
            .collect(Collectors.toMap(Payment::getPaymentId, Function.identity(), (a, b) -> a, LinkedHashMap::new));
        Optional<GovGrant> grant = grantRepo.findByProjectId(projectId);
        Map<Long, Obligation> obligations = grant.map(g -> obligationRepo
                .findByGrantIdOrderByDeadlineAscObligationIdAsc(g.getGrantId()).stream()
                .collect(Collectors.toMap(Obligation::getObligationId, Function.identity(), (a, b) -> a, LinkedHashMap::new)))
            .orElseGet(LinkedHashMap::new);
        Map<Long, BudgetLine> lines = grant.map(g -> lineRepo.findByGrantIdOrderByLineIdAsc(g.getGrantId()).stream()
                .collect(Collectors.toMap(BudgetLine::getLineId, Function.identity(), (a, b) -> a, LinkedHashMap::new)))
            .orElseGet(LinkedHashMap::new);
        Map<Long, EvidenceType> types = typeRepo.findAll().stream()
            .collect(Collectors.toMap(EvidenceType::getEvidenceTypeId, Function.identity()));
        return new Context(payments, obligations, lines, types, LocalDate.now(clock));
    }

    private record Context(Map<Long, Payment> payments, Map<Long, Obligation> obligations,
                           Map<Long, BudgetLine> lines, Map<Long, EvidenceType> types, LocalDate today) {

        void requireTarget(String type, Long id) {
            boolean ok = switch (type) {
                case "PAYMENT" -> payments.containsKey(id);
                case "OBLIGATION" -> obligations.containsKey(id);
                default -> throw new IllegalArgumentException("증빙 대상은 PAYMENT 또는 OBLIGATION입니다: " + type);
            };
            if (!ok) throw new NoSuchElementException(type + " not found: " + id);
        }

        Long lineIdOf(EvidenceItem i) {
            Payment p = "PAYMENT".equals(i.getTargetType()) ? payments.get(i.getTargetId()) : null;
            return p == null ? null : p.getBudgetLineId();
        }

        boolean missing(EvidenceItem i) {
            Payment p = "PAYMENT".equals(i.getTargetType()) ? payments.get(i.getTargetId()) : null;
            Obligation o = "OBLIGATION".equals(i.getTargetType()) ? obligations.get(i.getTargetId()) : null;
            return EvidenceCalculator.missing(i.getStatus(), i.getTargetType(),
                p == null ? null : p.getActualDate(),
                o == null ? null : o.getDoneDate(), o == null ? null : o.getDeadline(), today);
        }

        String targetName(EvidenceItem i) {
            if ("PAYMENT".equals(i.getTargetType())) {
                Payment p = payments.get(i.getTargetId());
                return p == null ? "(삭제된 집행)" : p.getName() + " " + PAY_TYPE.getOrDefault(p.getPayType(), p.getPayType());
            }
            Obligation o = obligations.get(i.getTargetId());
            return o == null ? "(삭제된 의무 일정)" : o.getTitle();
        }

        LocalDate targetDate(EvidenceItem i) {
            if ("PAYMENT".equals(i.getTargetType())) {
                Payment p = payments.get(i.getTargetId());
                return p == null ? null : p.getActualDate() != null ? p.getActualDate() : p.getPlannedDate();
            }
            Obligation o = obligations.get(i.getTargetId());
            return o == null ? null : o.getDeadline();
        }

        String typeName(EvidenceItem i) {
            EvidenceType t = types.get(i.getEvidenceTypeId());
            return t == null ? "?" : t.getName();
        }

        /** 대상 일자 → 대상 → 유형 정렬 순서 순 */
        Comparator<EvidenceItem> order() {
            return Comparator.<EvidenceItem, LocalDate>comparing(this::targetDate, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(EvidenceItem::getTargetType)
                .thenComparing(EvidenceItem::getTargetId)
                .thenComparing(i -> types.containsKey(i.getEvidenceTypeId()) ? types.get(i.getEvidenceTypeId()).getSortOrder() : 0);
        }

        EvidenceDtos.Item toItem(EvidenceItem i, Map<Long, Integer> files, Map<Long, String> confirmers) {
            Long lineId = lineIdOf(i);
            BudgetLine line = lineId == null ? null : lines.get(lineId);
            return new EvidenceDtos.Item(i.getEvidenceItemId(), i.getTargetType(), i.getTargetId(), targetName(i), targetDate(i),
                lineId, line == null ? null : line.getName(),
                i.getEvidenceTypeId(), typeName(i), i.getStatus(), missing(i), i.getNaReason(),
                i.getConfirmedBy() == null ? null : confirmers.get(i.getConfirmedBy()), i.getConfirmedAt(),
                files.getOrDefault(i.getEvidenceItemId(), 0));
        }
    }
}
