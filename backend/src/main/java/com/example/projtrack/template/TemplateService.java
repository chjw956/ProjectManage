package com.example.projtrack.template;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.audit.AuditRecorder;
import com.example.projtrack.auth.policy.UserContext;
import com.example.projtrack.evidence.EvidenceService;
import com.example.projtrack.evidence.domain.EvidenceType;
import com.example.projtrack.evidence.repository.EvidenceItemRepository;
import com.example.projtrack.evidence.repository.EvidenceTypeRepository;
import com.example.projtrack.gov.domain.BudgetLine;
import com.example.projtrack.gov.domain.GovGrant;
import com.example.projtrack.gov.domain.Obligation;
import com.example.projtrack.gov.repository.BudgetLineRepository;
import com.example.projtrack.gov.repository.GovGrantRepository;
import com.example.projtrack.gov.repository.ObligationRepository;
import com.example.projtrack.history.HistoryRecorder;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.repository.ProjectRepository;
import com.example.projtrack.template.TemplateCalculator.Dates;
import com.example.projtrack.template.TemplateCalculator.Spec;
import com.example.projtrack.template.domain.ProjectTemplate;
import com.example.projtrack.template.domain.TemplateItem;
import com.example.projtrack.template.dto.TemplateDtos.*;
import com.example.projtrack.template.repository.ProjectTemplateRepository;
import com.example.projtrack.template.repository.TemplateItemRepository;
import com.example.projtrack.wbs.domain.Milestone;
import com.example.projtrack.wbs.domain.Task;
import com.example.projtrack.wbs.repository.MilestoneRepository;
import com.example.projtrack.wbs.repository.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 사업 템플릿 (slice-admin.md §E, 결정 A-7·A-8, 설계 D-8).
 *
 * <ul>
 *   <li>조회·미리 보기: 재직 사용자 (새 사업 등록 창). 사용 안 함 템플릿은 PMO만 본다</li>
 *   <li>생성·수정·복제·사업에서 만들기: PMO, 감사 로그 {@code TEMPLATE_CHANGED}</li>
 *   <li>적용: 새 사업 등록과 같은 트랜잭션에서 실제 행을 복사해 만든다</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Transactional
public class TemplateService {

    static final Set<String> KINDS = Set.of("PROCESS", "TASK", "MILESTONE", "OBLIGATION", "BUDGET_LINE");
    static final Set<String> GOV_ONLY = Set.of("OBLIGATION", "BUDGET_LINE");
    static final Set<String> OBLIGATION_TYPES = Set.of("REPORT", "SETTLEMENT", "OUTCOME", "OTHER");
    static final Set<String> MILESTONE_TYPES = Set.of("REVIEW", "REPORT", "SUBMIT", "DELIVERY", "ESTABLISH", "DECISION");
    static final int MAX_ITEMS = 300;

    private final ProjectTemplateRepository templateRepo;
    private final TemplateItemRepository itemRepo;
    private final EvidenceTypeRepository evidenceTypeRepo;
    private final EvidenceItemRepository evidenceItemRepo;
    private final EvidenceService evidenceService;
    private final ProjectRepository projectRepo;
    private final TaskRepository taskRepo;
    private final MilestoneRepository milestoneRepo;
    private final GovGrantRepository grantRepo;
    private final ObligationRepository obligationRepo;
    private final BudgetLineRepository lineRepo;
    private final ProjectAccessChecker accessChecker;
    private final AuditRecorder audit;
    private final HistoryRecorder history;

    // =========================================================================
    // 조회
    // =========================================================================

    @Transactional(readOnly = true)
    public List<TemplateSummary> list(boolean includeInactive) {
        UserContext me = accessChecker.requireActiveUser();
        boolean all = includeInactive && me.hasRole("PMO");
        return templateRepo.findAllByOrderByProjectTypeAscNameAsc().stream()
            .filter(t -> all || t.isActive())
            .map(t -> {
                var items = itemRepo.findByTemplateIdOrderBySortOrderAscItemIdAsc(t.getTemplateId());
                Map<String, Long> c = items.stream().collect(Collectors.groupingBy(TemplateItem::getKind, Collectors.counting()));
                return new TemplateSummary(t.getTemplateId(), t.getName(), t.getProjectType(), t.getDescription(),
                    t.getDefaultMonths(), t.isActive(), count(c, "PROCESS"), count(c, "TASK"), count(c, "MILESTONE"),
                    count(c, "OBLIGATION"), count(c, "BUDGET_LINE"));
            })
            .toList();
    }

    @Transactional(readOnly = true)
    public TemplateDetail get(Long templateId) {
        UserContext me = accessChecker.requireActiveUser();
        ProjectTemplate t = load(templateId);
        if (!t.isActive() && !me.hasRole("PMO")) throw new NoSuchElementException("Template not found: " + templateId);
        return toDetail(t);
    }

    /** 기준일(협약 시작일)과 기간을 넣어 실제 날짜를 본다. months가 없으면 템플릿 기본 기간 */
    @Transactional(readOnly = true)
    public TemplatePreview preview(Long templateId, LocalDate start, Integer months, LocalDate endOverride) {
        TemplateDetail d = get(templateId);
        if (start == null) throw new IllegalArgumentException("기준일(협약 시작일)을 입력하세요.");
        LocalDate end = endOverride != null ? endOverride
            : TemplateCalculator.endDate(start, months == null ? d.defaultMonths() : months);
        if (end.isBefore(start)) throw new IllegalArgumentException("종료일은 시작일 이후여야 합니다.");
        Map<Long, Dates> dates = TemplateCalculator.schedule(specs(d.items()), start, end);
        List<TemplatePreviewRow> rows = new ArrayList<>();
        for (TemplateItemSpec i : d.items()) {
            Dates x = dates.get(Long.valueOf(i.key()));
            rows.add(new TemplatePreviewRow(i.key(), i.kind(), i.parentKey(), i.name(),
                x == null ? null : x.start(), x == null ? null : x.end()));
        }
        return new TemplatePreview(start, end, rows);
    }

    // =========================================================================
    // 편집 (PMO)
    // =========================================================================

    public TemplateDetail create(TemplateRequest req) {
        UserContext me = accessChecker.requirePmo();
        ProjectTemplate t = new ProjectTemplate();
        applyHeader(t, req, true);
        templateRepo.save(t);
        replaceItems(t, req.items());
        auditChange(me, t, "CREATE");
        return toDetail(t);
    }

    public TemplateDetail update(Long templateId, TemplateRequest req) {
        UserContext me = accessChecker.requirePmo();
        ProjectTemplate t = load(templateId);
        applyHeader(t, req, false);
        templateRepo.save(t);
        if (req.items() != null) replaceItems(t, req.items());
        auditChange(me, t, "UPDATE");
        return toDetail(t);
    }

    public TemplateDetail copy(Long templateId) {
        UserContext me = accessChecker.requirePmo();
        TemplateDetail src = toDetail(load(templateId));
        ProjectTemplate t = new ProjectTemplate();
        t.setName(src.name() + " (복사본)");
        t.setProjectType(src.projectType());
        t.setDescription(src.description());
        t.setDefaultMonths(src.defaultMonths());
        t.setActive(false);   // 복사본은 다듬은 뒤 켠다
        templateRepo.save(t);
        replaceItems(t, src.items());
        auditChange(me, t, "COPY");
        return toDetail(t);
    }

    /**
     * 기존 사업의 공정·Task·마일스톤·의무 일정·비목을 오프셋으로 바꿔 새 템플릿 초안을 만든다 (결정 A-8).
     * 기준일은 협약 시작일(정부사업, 없으면 사업 시작일). 사업 종료 뒤 의무 일정(성과 보고 등)은 종료일 기준으로 둔다.
     * PMO만, 기밀 사업은 안 된다. 사용 안 함 상태로 만든다.
     */
    public TemplateDetail fromProject(Long projectId, TemplateFromProjectRequest req) {
        UserContext me = accessChecker.requirePmo();
        accessChecker.checkRead(projectId);
        Project p = projectRepo.findById(projectId)
            .orElseThrow(() -> new NoSuchElementException("Project not found: " + projectId));
        if ("SECRET".equals(p.getSecurityLevel())) {
            throw new AccessDeniedException("기밀 사업으로는 템플릿을 만들 수 없습니다.");
        }
        Optional<GovGrant> grant = "GOV".equals(p.getType()) ? grantRepo.findByProjectId(projectId) : Optional.empty();
        LocalDate base = grant.map(GovGrant::getAgreementStart).filter(Objects::nonNull).orElse(p.getStartDate());
        LocalDate end = grant.map(GovGrant::getAgreementEnd).filter(Objects::nonNull).orElse(p.getEndDate());
        if (base == null) throw new IllegalArgumentException("사업 시작일(협약 시작일)이 없어 일정을 오프셋으로 바꿀 수 없습니다.");

        List<TemplateItemSpec> items = new ArrayList<>();
        int key = 0;
        for (Task proc : taskRepo.findByProjectProjectIdAndParentIsNullOrderBySortOrderAsc(projectId)) {
            String pk = String.valueOf(++key);
            items.add(range(pk, "PROCESS", null, proc.getName(), proc.getDept(), base, proc.getPlannedStart(), proc.getPlannedEnd()));
            for (Task t : taskRepo.findByParentTaskIdOrderBySortOrderAsc(proc.getTaskId())) {
                items.add(range(String.valueOf(++key), "TASK", pk, t.getName(), t.getDept(), base, t.getPlannedStart(), t.getPlannedEnd()));
            }
        }
        for (Milestone m : milestoneRepo.findByProjectProjectIdOrderByPlannedDateAsc(projectId)) {
            items.add(new TemplateItemSpec(String.valueOf(++key), "MILESTONE", null, m.getName(), null, "START",
                TemplateCalculator.offset(base, m.getPlannedDate()), null, m.getType(), null, List.of()));
        }
        if (grant.isPresent()) {
            Long grantId = grant.get().getGrantId();
            Set<Long> defaultOblTypes = evidenceTypeRepo
                .findByActiveTrueAndDefaultTargetOrderBySortOrderAscEvidenceTypeIdAsc("OBLIGATION").stream()
                .map(EvidenceType::getEvidenceTypeId).collect(Collectors.toSet());
            for (Obligation o : obligationRepo.findByGrantIdOrderByDeadlineAscObligationIdAsc(grantId)) {
                boolean afterEnd = end != null && o.getDeadline().isAfter(end);
                List<Long> extra = evidenceItemRepo
                    .findByTargetTypeAndTargetIdInOrderByEvidenceItemIdAsc("OBLIGATION", List.of(o.getObligationId())).stream()
                    .map(e -> e.getEvidenceTypeId()).filter(id -> !defaultOblTypes.contains(id)).distinct().toList();
                items.add(new TemplateItemSpec(String.valueOf(++key), "OBLIGATION", null, o.getTitle(), null,
                    afterEnd ? "END" : "START", TemplateCalculator.offset(afterEnd ? end : base, o.getDeadline()), null,
                    null, o.getType(), extra));
            }
            for (BudgetLine l : lineRepo.findByGrantIdOrderByLineIdAsc(grantId)) {
                items.add(new TemplateItemSpec(String.valueOf(++key), "BUDGET_LINE", null, l.getName(), null, "START",
                    null, null, null, null, List.of()));
            }
        }
        int months = end == null ? 12
            : (int) Math.min(TemplateCalculator.MAX_MONTHS, Math.max(1, ChronoUnit.MONTHS.between(base, end.plusDays(1))));
        String name = req == null || req.name() == null || req.name().isBlank() ? p.getName() + " 기준 템플릿" : req.name().strip();

        ProjectTemplate t = new ProjectTemplate();
        t.setName(name);
        t.setProjectType(p.getType());
        t.setDescription("사업 '" + p.getName() + "'에서 만든 초안");
        t.setDefaultMonths(months);
        t.setActive(false);
        templateRepo.save(t);
        replaceItems(t, items);
        auditChange(me, t, "FROM_PROJECT:" + projectId);
        return toDetail(t);
    }

    // =========================================================================
    // 적용 (새 사업 등록과 같은 트랜잭션, 호출자가 등록 권한을 확인한다)
    // =========================================================================

    /** @return 만든 건수 요약 (타임라인 요약에 쓴다) */
    public String apply(Project project, Long templateId, LocalDate start, LocalDate end) {
        ProjectTemplate t = load(templateId);
        if (!t.isActive()) throw new IllegalArgumentException("사용하지 않는 템플릿입니다.");
        if (!t.getProjectType().equals(project.getType())) {
            throw new IllegalArgumentException("사업 유형과 템플릿 유형이 다릅니다.");
        }
        List<TemplateItem> items = itemRepo.findByTemplateIdOrderBySortOrderAscItemIdAsc(templateId);
        Map<Long, Dates> dates = TemplateCalculator.schedule(items.stream().map(TemplateService::spec).toList(), start, end);
        Long projectId = project.getProjectId();

        Map<Long, Task> processes = new HashMap<>();
        int procOrder = 0;
        Map<Long, Integer> subOrder = new HashMap<>();
        int nProc = 0, nTask = 0, nMs = 0, nObl = 0, nLine = 0;
        for (TemplateItem i : items) {
            if (!"PROCESS".equals(i.getKind())) continue;
            Task task = newTask(project, null, i, dates.get(i.getItemId()), ++procOrder);
            processes.put(i.getItemId(), taskRepo.save(task));
            nProc++;
        }
        for (TemplateItem i : items) {
            if (!"TASK".equals(i.getKind())) continue;
            Task parent = processes.get(i.getParentItemId());
            int order = subOrder.merge(i.getParentItemId(), 1, Integer::sum);
            taskRepo.save(newTask(project, parent, i, dates.get(i.getItemId()), order));
            nTask++;
        }
        for (TemplateItem i : items) {
            if (!"MILESTONE".equals(i.getKind())) continue;
            Milestone m = new Milestone();
            m.setProject(project);
            m.setName(i.getName());
            m.setType(i.getMilestoneType());
            m.setPlannedDate(dates.get(i.getItemId()).start());
            milestoneRepo.save(m);
            nMs++;
        }
        if ("GOV".equals(project.getType())) {
            GovGrant g = grantRepo.findByProjectId(projectId).orElseGet(() -> {
                GovGrant ng = new GovGrant();
                ng.setProjectId(projectId);
                ng.setAgreementStart(start);
                ng.setAgreementEnd(end);
                return grantRepo.save(ng);
            });
            for (TemplateItem i : items) {
                if ("OBLIGATION".equals(i.getKind())) {
                    Obligation o = new Obligation();
                    o.setGrantId(g.getGrantId());
                    o.setType(i.getObligationType());
                    o.setTitle(i.getName());
                    o.setDeadline(dates.get(i.getItemId()).start());
                    obligationRepo.save(o);
                    evidenceService.addTypesFor(projectId, "OBLIGATION", o.getObligationId(), i.getEvidenceTypeIds());
                    nObl++;
                } else if ("BUDGET_LINE".equals(i.getKind())) {
                    BudgetLine l = new BudgetLine();
                    l.setGrantId(g.getGrantId());
                    l.setName(i.getName());
                    l.setBudget(BigDecimal.ZERO);   // 금액은 협약 후 PM이 입력
                    lineRepo.save(l);
                    nLine++;
                }
            }
        }
        String summary = "템플릿 '" + t.getName() + "'로 구성: 공정 " + nProc + " · Task " + nTask + " · 마일스톤 " + nMs
            + ("GOV".equals(project.getType()) ? " · 의무 일정 " + nObl + " · 비목 " + nLine : "");
        history.record(projectId, "TEMPLATE_APPLIED", summary, null,
            Map.of("templateId", templateId, "start", start.toString(), "end", end.toString()), null, "PROJECT", projectId);
        return summary;
    }

    /** 사업 종료일이 없을 때 템플릿 기본 기간으로 정한다 */
    @Transactional(readOnly = true)
    public LocalDate defaultEnd(Long templateId, LocalDate start) {
        return TemplateCalculator.endDate(start, load(templateId).getDefaultMonths());
    }

    // =========================================================================
    // 내부
    // =========================================================================

    private ProjectTemplate load(Long templateId) {
        return templateRepo.findById(templateId)
            .orElseThrow(() -> new NoSuchElementException("Template not found: " + templateId));
    }

    private static int count(Map<String, Long> c, String kind) {
        return c.getOrDefault(kind, 0L).intValue();
    }

    private void applyHeader(ProjectTemplate t, TemplateRequest req, boolean creating) {
        if (req == null) throw new IllegalArgumentException("요청 본문이 없습니다.");
        if (creating || req.name() != null) {
            if (req.name() == null || req.name().isBlank()) throw new IllegalArgumentException("템플릿 이름을 입력하세요.");
            t.setName(req.name().strip());
        }
        if (creating || req.projectType() != null) {
            if (!Set.of("INTERNAL", "GOV").contains(req.projectType())) {
                throw new IllegalArgumentException("사업 유형은 INTERNAL·GOV입니다.");
            }
            t.setProjectType(req.projectType());
        }
        if (req.description() != null) t.setDescription(req.description().isBlank() ? null : req.description().strip());
        if (req.defaultMonths() != null) {
            TemplateCalculator.endDate(LocalDate.of(2000, 1, 1), req.defaultMonths());   // 범위 검사
            t.setDefaultMonths(req.defaultMonths());
        }
        if (req.active() != null) t.setActive(req.active());
        if (creating && req.items() == null) throw new IllegalArgumentException("항목 목록이 필요합니다 (빈 목록 가능).");
    }

    /** 항목을 요청 목록으로 통째로 바꾼다. 검증 후 저장 */
    private void replaceItems(ProjectTemplate t, List<TemplateItemSpec> items) {
        validate(t.getProjectType(), items);
        // Task를 먼저 지운다 (공정을 먼저 지우면 DB가 Task를 함께 지워 JPA 삭제가 어긋난다)
        List<TemplateItem> old = new ArrayList<>(itemRepo.findByTemplateIdOrderBySortOrderAscItemIdAsc(t.getTemplateId()));
        old.sort(Comparator.comparing((TemplateItem x) -> !"TASK".equals(x.getKind())));
        itemRepo.deleteAll(old);
        itemRepo.flush();
        Map<String, Long> idByKey = new HashMap<>();
        int order = 0;
        // 공정을 먼저 저장해 Task가 ID로 가리킬 수 있게 한다 (정렬 순서는 요청 순서)
        Map<TemplateItemSpec, Integer> orderOf = new IdentityHashMap<>();
        for (TemplateItemSpec i : items) orderOf.put(i, ++order);
        for (boolean tasks : new boolean[] {false, true}) {
            for (TemplateItemSpec i : items) {
                if ("TASK".equals(i.kind()) != tasks) continue;
                TemplateItem e = new TemplateItem();
                e.setTemplateId(t.getTemplateId());
                e.setKind(i.kind());
                e.setParentItemId(tasks ? idByKey.get(i.parentKey()) : null);
                e.setName(i.name().strip());
                e.setDept(i.dept() == null || i.dept().isBlank() ? null : i.dept().strip());
                e.setAnchor(i.anchor() == null ? "START" : i.anchor());
                e.setStartOffset(i.startOffset());
                e.setEndOffset(i.endOffset());
                e.setMilestoneType("MILESTONE".equals(i.kind()) ? i.milestoneType() : null);
                e.setObligationType("OBLIGATION".equals(i.kind()) ? i.obligationType() : null);
                e.setSortOrder(orderOf.get(i));
                if ("OBLIGATION".equals(i.kind()) && i.evidenceTypeIds() != null) {
                    e.setEvidenceTypeIds(new LinkedHashSet<>(i.evidenceTypeIds()));
                }
                itemRepo.save(e);
                idByKey.put(i.key(), e.getItemId());
            }
        }
    }

    private void validate(String projectType, List<TemplateItemSpec> items) {
        if (items.size() > MAX_ITEMS) throw new IllegalArgumentException("항목은 " + MAX_ITEMS + "개까지입니다.");
        Map<String, TemplateItemSpec> byKey = new HashMap<>();
        for (TemplateItemSpec i : items) {
            if (i.key() == null || i.key().isBlank()) throw new IllegalArgumentException("항목 key가 필요합니다.");
            if (byKey.put(i.key(), i) != null) throw new IllegalArgumentException("항목 key가 중복됩니다: " + i.key());
        }
        Set<Long> activeTypes = evidenceTypeRepo.findAll().stream().filter(EvidenceType::isActive)
            .map(EvidenceType::getEvidenceTypeId).collect(Collectors.toSet());
        for (TemplateItemSpec i : items) {
            String where = "항목 '" + (i.name() == null ? i.key() : i.name()) + "': ";
            if (!KINDS.contains(i.kind())) throw new IllegalArgumentException(where + "알 수 없는 종류 " + i.kind());
            if ("INTERNAL".equals(projectType) && GOV_ONLY.contains(i.kind())) {
                throw new IllegalArgumentException(where + "사내 사업 템플릿에는 의무 일정·비목을 넣지 않습니다.");
            }
            if (i.name() == null || i.name().isBlank()) throw new IllegalArgumentException(where + "이름을 입력하세요.");
            if (i.anchor() != null && !Set.of("START", "END").contains(i.anchor())) {
                throw new IllegalArgumentException(where + "기준점은 START·END입니다.");
            }
            if ("TASK".equals(i.kind())) {
                TemplateItemSpec parent = i.parentKey() == null ? null : byKey.get(i.parentKey());
                if (parent == null || !"PROCESS".equals(parent.kind())) {
                    throw new IllegalArgumentException(where + "세부 Task는 상위 공정을 가리켜야 합니다.");
                }
            } else if (i.parentKey() != null) {
                throw new IllegalArgumentException(where + "상위 항목은 세부 Task만 가질 수 있습니다.");
            }
            if ("OBLIGATION".equals(i.kind()) && !OBLIGATION_TYPES.contains(i.obligationType())) {
                throw new IllegalArgumentException(where + "의무 일정 유형(REPORT·SETTLEMENT·OUTCOME·OTHER)을 고르세요.");
            }
            if ("MILESTONE".equals(i.kind()) && i.milestoneType() != null && !MILESTONE_TYPES.contains(i.milestoneType())) {
                throw new IllegalArgumentException(where + "알 수 없는 마일스톤 유형 " + i.milestoneType());
            }
            if (!"BUDGET_LINE".equals(i.kind()) && i.startOffset() == null) {
                throw new IllegalArgumentException(where + "시작(날짜) 오프셋을 입력하세요.");
            }
            if (i.evidenceTypeIds() != null && !i.evidenceTypeIds().isEmpty()) {
                if (!"OBLIGATION".equals(i.kind())) throw new IllegalArgumentException(where + "추가 증빙은 의무 일정만 정합니다.");
                if (!activeTypes.containsAll(i.evidenceTypeIds())) {
                    throw new IllegalArgumentException(where + "없거나 사용하지 않는 증빙 유형이 있습니다.");
                }
            }
        }
        // 오프셋이 거꾸로인지는 임의 기준일로 계산해 본다
        TemplateCalculator.schedule(specs(items), LocalDate.of(2000, 1, 1), LocalDate.of(2000, 12, 31));
    }

    /** 요청 항목 → 계산용 Spec (key를 숫자로 쓸 수 없으면 순번) */
    private static List<Spec> specs(List<TemplateItemSpec> items) {
        Map<String, Long> ids = new HashMap<>();
        long n = 0;
        for (TemplateItemSpec i : items) {
            Long id;
            try {
                id = Long.valueOf(i.key());
            } catch (NumberFormatException e) {
                id = -(++n);
            }
            ids.put(i.key(), id);
        }
        return items.stream().map(i -> new Spec(ids.get(i.key()), i.kind(),
            i.parentKey() == null ? null : ids.get(i.parentKey()),
            i.anchor() == null ? "START" : i.anchor(), i.startOffset(), i.endOffset())).toList();
    }

    private static Spec spec(TemplateItem i) {
        return new Spec(i.getItemId(), i.getKind(), i.getParentItemId(), i.getAnchor(), i.getStartOffset(), i.getEndOffset());
    }

    private TemplateDetail toDetail(ProjectTemplate t) {
        List<TemplateItemSpec> items = itemRepo.findByTemplateIdOrderBySortOrderAscItemIdAsc(t.getTemplateId()).stream()
            .map(i -> new TemplateItemSpec(String.valueOf(i.getItemId()), i.getKind(),
                i.getParentItemId() == null ? null : String.valueOf(i.getParentItemId()), i.getName(), i.getDept(),
                i.getAnchor(), i.getStartOffset(), i.getEndOffset(), i.getMilestoneType(), i.getObligationType(),
                List.copyOf(i.getEvidenceTypeIds())))
            .toList();
        return new TemplateDetail(t.getTemplateId(), t.getName(), t.getProjectType(), t.getDescription(), t.getDefaultMonths(),
            t.isActive(), items);
    }

    private static TemplateItemSpec range(String key, String kind, String parentKey, String name, String dept, LocalDate base,
                              LocalDate s, LocalDate e) {
        Integer so = s == null ? (e == null ? 0 : TemplateCalculator.offset(base, e)) : TemplateCalculator.offset(base, s);
        Integer eo = e == null ? null : TemplateCalculator.offset(base, e);
        return new TemplateItemSpec(key, kind, parentKey, name, dept, "START", so, eo, null, null, List.of());
    }

    private static Task newTask(Project project, Task parent, TemplateItem i, Dates d, int order) {
        Task task = new Task();
        task.setProject(project);
        task.setParent(parent);
        task.setName(i.getName());
        task.setDept(i.getDept());
        task.setPlannedStart(d.start());
        task.setPlannedEnd(d.end());
        task.setSortOrder(order);
        return task;
    }

    private void auditChange(UserContext me, ProjectTemplate t, String op) {
        audit.event(me.userId(), me.username(), "TEMPLATE_CHANGED", null,
            Map.of("templateId", t.getTemplateId(), "name", t.getName(), "op", op, "active", t.isActive()));
    }
}
