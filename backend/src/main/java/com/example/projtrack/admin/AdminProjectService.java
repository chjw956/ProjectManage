package com.example.projtrack.admin;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.auth.repository.DeptRepository;
import com.example.projtrack.budget.PaymentCalculator;
import com.example.projtrack.budget.repository.PaymentRepository;
import com.example.projtrack.history.domain.TimelineEvent;
import com.example.projtrack.history.repository.TimelineEventRepository;
import com.example.projtrack.project.ProjectService;
import com.example.projtrack.project.repository.ProjectMemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 관리자 콘솔 전체 사업 표 (PMO 전용, slice-admin.md §B).
 *
 * <ul>
 *   <li>조회 범위는 대시보드와 같다(PMO: 일반·대외비 전체, 기밀은 이름·상태만, 열람 권한이 있으면 조회)</li>
 *   <li>목록 조회는 감사 로그에 남기지 않는다 (결정 A-5). 이름·집계만 보여 주고 금액은 없다</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminProjectService {

    private final ProjectAccessChecker accessChecker;
    private final ProjectService projectService;
    private final ProjectMemberRepository memberRepo;
    private final AppUserRepository userRepo;
    private final DeptRepository deptRepo;
    private final PaymentRepository paymentRepo;
    private final TimelineEventRepository eventRepo;
    private final Clock clock;

    /**
     * @param q        사업명 검색 (대소문자 무시)
     * @param type     INTERNAL / GOV / null(전체)
     * @param archived "active"(기본, 보관 제외) / "archived"(보관만) / "all"
     */
    public List<AdminProjectRow> list(String q, String type, String archived) {
        accessChecker.requirePmo();
        String mode = archived == null || archived.isBlank() ? "active" : archived;
        if (!List.of("active", "archived", "all").contains(mode)) {
            throw new IllegalArgumentException("archived는 active·archived·all 중 하나입니다.");
        }
        if (type != null && !type.isBlank() && !List.of("INTERNAL", "GOV").contains(type)) {
            throw new IllegalArgumentException("알 수 없는 사업 유형: " + type);
        }
        String needle = q == null ? "" : q.strip().toLowerCase(Locale.ROOT);
        LocalDate today = LocalDate.now(clock);

        return projectService.listProjectSummaries(true).stream()
            .filter(d -> switch (mode) {
                case "archived" -> d.project().isArchived();
                case "all" -> true;
                default -> !d.project().isArchived();
            })
            .filter(d -> needle.isEmpty() || d.project().getName().toLowerCase(Locale.ROOT).contains(needle))
            .filter(d -> type == null || type.isBlank() || (!d.masked() && type.equals(d.project().getType())))
            .map(d -> d.masked() ? masked(d) : row(d, today))
            .sorted(Comparator.comparing(AdminProjectRow::archived)
                .thenComparing(AdminProjectRow::name))
            .toList();
    }

    private AdminProjectRow masked(ProjectService.ProjectSummaryData d) {
        var p = d.project();
        return new AdminProjectRow(p.getProjectId(), p.getName(), null, null, null, List.of(),
            d.statusSignal().status(), List.of(), null, null, null, null, null,
            p.isArchived(), null, true, false);
    }

    private AdminProjectRow row(ProjectService.ProjectSummaryData d, LocalDate today) {
        var p = d.project();
        Long id = p.getProjectId();
        List<AdminProjectRow.PmRef> pms = memberRepo.findActiveByProjectAndRole(id, "PM", today).stream()
            .map(m -> m.getUserId()).distinct()
            .map(uid -> new AdminProjectRow.PmRef(uid,
                userRepo.findById(uid).map(u -> u.getDisplayName()).orElse("?")))
            .toList();
        String deptName = p.getOwnerDeptCode() == null ? null
            : deptRepo.findById(p.getOwnerDeptCode()).map(x -> x.getDeptName()).orElse(p.getOwnerDeptCode());

        var items = paymentRepo.findByProjectIdOrderByPlannedDateAscPaymentIdAsc(id).stream()
            .map(x -> new PaymentCalculator.Item(x.getPlannedDate(), x.getPlannedAmount(), x.getActualDate(),
                x.getActualAmount(), x.getExecutorType(), x.isCheckFlag()))
            .toList();
        var sum = PaymentCalculator.summarize(items, today);
        var rate = PaymentCalculator.rate(sum.plannedTotal(), sum.executedTotal());

        LocalDate last = eventRepo.findByProjectProjectIdOrderByEventDateDesc(id, PageRequest.of(0, 1))
            .stream().findFirst().map(TimelineEvent::getEventDate).orElse(null);
        Long oblDDay = d.nextObligation() == null ? null
            : ChronoUnit.DAYS.between(d.nextObligation().getDeadline(), today);

        return new AdminProjectRow(id, p.getName(), p.getType(), p.getSecurityLevel(), deptName, pms,
            d.statusSignal().status(), d.statusSignal().reasons(), d.progress(), oblDDay, d.evidenceMissing(),
            rate, last, p.isArchived(), p.getArchivedAt(), false,
            !p.isArchived() && !"SECRET".equals(p.getSecurityLevel()));
    }
}
