package com.example.projtrack.project;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.policy.ProjectScope;
import com.example.projtrack.budget.repository.PaymentRepository;
import com.example.projtrack.gov.domain.Obligation;
import com.example.projtrack.gov.repository.GovGrantRepository;
import com.example.projtrack.gov.repository.ObligationRepository;
import com.example.projtrack.history.domain.Issue;
import com.example.projtrack.history.domain.TimelineEvent;
import com.example.projtrack.history.repository.IssueRepository;
import com.example.projtrack.history.repository.TimelineEventRepository;
import com.example.projtrack.nas.NasService;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.domain.ProjectMember;
import com.example.projtrack.project.repository.ProjectMemberRepository;
import com.example.projtrack.project.dto.CreateProjectRequest;
import com.example.projtrack.project.repository.ProjectRepository;
import com.example.projtrack.wbs.TaskCalculator;
import com.example.projtrack.wbs.domain.Milestone;
import com.example.projtrack.wbs.domain.Task;
import com.example.projtrack.wbs.repository.MilestoneRepository;
import com.example.projtrack.wbs.repository.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class ProjectService {

    private final ProjectRepository projectRepo;
    private final TimelineEventRepository eventRepo;
    private final IssueRepository issueRepo;
    private final MilestoneRepository milestoneRepo;
    private final TaskRepository taskRepo;
    private final TaskCalculator taskCalc;
    private final ProjectStatusCalculator statusCalculator;
    private final ProjectAccessChecker accessChecker;
    private final Clock clock;
    private final NasService nasService;
    private final ProjectMemberRepository memberRepo;
    private final PaymentRepository paymentRepo;
    private final GovGrantRepository grantRepo;
    private final ObligationRepository obligationRepo;
    private final com.example.projtrack.evidence.EvidenceService evidenceService;
    private final com.example.projtrack.auth.repository.DeptRepository deptRepo;
    private final com.example.projtrack.auth.repository.AppUserRepository userRepo;
    private final com.example.projtrack.template.TemplateService templateService;
    private final com.example.projtrack.history.HistoryRecorder history;

    // -------------------------------------------------------------------------
    // 사업 등록
    // -------------------------------------------------------------------------

    @Transactional
    public ProjectSummaryData createProject(CreateProjectRequest req) {
        // D3: 재직 중인 모든 사용자가 등록 가능. 등록자 = PM, 주관 부서 = 등록자 부서
        var creator = accessChecker.requireActiveUser();

        var project = new Project();
        project.setName(req.name());
        project.setType(req.type());
        project.setPhase(req.phase());
        project.setStartDate(req.startDate());
        project.setEndDate(req.endDate());
        if (req.templateId() != null) {
            if (req.startDate() == null) {
                throw new IllegalArgumentException("템플릿을 쓰려면 시작일(협약 시작일)을 입력하세요.");
            }
            if (req.endDate() == null) project.setEndDate(templateService.defaultEnd(req.templateId(), req.startDate()));
            if (project.getEndDate().isBefore(project.getStartDate())) {
                throw new IllegalArgumentException("종료일은 시작일 이후여야 합니다.");
            }
        }
        project.setSummary(req.summary());
        // status = "NORMAL" (기본값), securityLevel = "NORMAL" (기본값)
        project.setOwnerDeptCode(creator.deptCode());
        var saved = projectRepo.save(project);

        var pm = new ProjectMember();
        pm.setProject(saved);
        pm.setUserId(creator.userId());
        pm.setRole("PM");
        pm.setJoinedAt(LocalDate.now(clock));
        memberRepo.save(pm);

        // 사업 등록을 타임라인 첫 기록으로 남긴다 (logging-review.md L-E, 중요도 2)
        java.util.Map<String, Object> created = new java.util.LinkedHashMap<>();
        created.put("name", saved.getName());
        created.put("type", saved.getType());
        created.put("startDate", saved.getStartDate());
        created.put("endDate", saved.getEndDate());
        created.put("templateId", req.templateId());
        history.record(saved.getProjectId(), "PROJECT_CREATED", "사업 등록: " + saved.getName(),
            null, created, null, "PROJECT", saved.getProjectId(), com.example.projtrack.history.HistoryRecorder.IMPORTANCE_MAJOR);

        // 증적자료 폴더(선택): 같은 트랜잭션에서 등록 → 실패 시 사업 등록도 롤백
        if (hasText(req.evidenceFolderPath())) {
            if (!hasText(req.evidenceFolderLabel())) {
                throw new IllegalArgumentException("증적자료 폴더 경로를 입력하면 폴더 이름도 입력해야 합니다.");
            }
            nasService.createFolder(saved.getProjectId(),
                req.evidenceFolderLabel().strip(), req.evidenceFolderPath().strip(), null);
        }

        // 사업 템플릿(선택): 같은 트랜잭션에서 구성 → 실패하면 사업 등록도 롤백
        if (req.templateId() != null) {
            templateService.apply(saved, req.templateId(), saved.getStartDate(), saved.getEndDate());
        }

        var statusSignal = new ProjectStatusCalculator.StatusSignal("NORMAL", List.of());
        return new ProjectSummaryData(saved, 0, 0L, statusSignal, null);
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    // -------------------------------------------------------------------------
    // 사업 목록
    // -------------------------------------------------------------------------

    /**
     * 사업 목록 — 카드 요약 데이터 포함. 포트폴리오 대시보드(F1) 용.
     *
     * <ul>
     *   <li>조회 범위 NONE인 사업은 제외한다</li>
     *   <li>MASKED(기밀 사업의 비참여 팀장·관리자)는 이름·상태 신호만 남긴다. 사유도 비운다</li>
     * </ul>
     */
    public List<ProjectSummaryData> listProjectSummaries() {
        return listProjectSummaries(false);
    }

    /** @param includeArchived 보관(종료) 사업도 포함 (대시보드 "보관 포함", slice-admin.md A-2) */
    public List<ProjectSummaryData> listProjectSummaries(boolean includeArchived) {
        List<Project> projects = projectRepo.findAll().stream()
            .filter(p -> includeArchived || !p.isArchived()).toList();
        Map<Long, ProjectScope> scopes = accessChecker.scopeOf(projects);
        LocalDate today = LocalDate.now(clock);
        return projects.stream()
            .filter(p -> scopes.get(p.getProjectId()).visibleInList())
            .map(p -> scopes.get(p.getProjectId()) == ProjectScope.MASKED
                ? ProjectSummaryData.masked(p, buildSummaryData(p, today).statusSignal())
                : buildSummaryData(p, today))
            .toList();
    }

    // -------------------------------------------------------------------------
    // 사업 홈 요약
    // -------------------------------------------------------------------------

    public ProjectHomeData getHome(Long projectId) {
        accessChecker.checkRead(projectId);

        Project project = projectRepo.findById(projectId)
            .orElseThrow(() -> new NoSuchElementException("Project not found: " + projectId));

        // 최근 동향 5건: 중요도 1 이상 (업무 카드 정방향 이동 같은 잦은 기록은 제외, slice-collab-work §A)
        List<TimelineEvent> recentEvents = eventRepo
            .findByProjectProjectIdAndImportanceGreaterThanEqualOrderByEventDateDescEventIdDesc(
                projectId, 1, PageRequest.of(0, 5));

        // 열린 이슈 수 (CLOSED 제외)
        long openIssueCount = issueRepo.countByProjectProjectIdAndStatusNot(projectId, "CLOSED");

        // 마일스톤 목록
        List<Milestone> milestones =
            milestoneRepo.findByProjectProjectIdOrderByPlannedDateAsc(projectId);
        LocalDate today = LocalDate.now(clock);

        // 다음 마일스톤: 가장 가까운 미래의 비완료 마일스톤
        Milestone nextMilestone = milestones.stream()
            .filter(m -> !"DONE".equals(m.getStatus()))
            .filter(m -> m.getPlannedDate() != null && !m.getPlannedDate().isBefore(today))
            .findFirst()
            .orElse(null);

        // 사업 상태 신호
        List<Issue> openIssues = issueRepo.findByProjectProjectIdAndStatusNot(projectId, "CLOSED");
        // 미갱신 판정은 모든 활동(카드 이동 포함)의 마지막 날짜로 한다
        LocalDate lastEventDate = eventRepo.findTopByProjectProjectIdOrderByEventDateDesc(projectId)
            .map(TimelineEvent::getEventDate).orElse(null);

        var statusInput = new ProjectStatusCalculator.StatusInput(
            milestones.stream()
                .map(m -> new ProjectStatusCalculator.MilestoneInfo(m.getPlannedDate(), m.getStatus()))
                .toList(),
            openIssues.stream()
                .map(i -> new ProjectStatusCalculator.IssueInfo(i.getGrade(), i.getStatus(), i.getTargetDate()))
                .toList(),
            lastEventDate,
            (int) paymentRepo.countDelayed(projectId, today), (int) obligationRepo.countOverdue(projectId, today)
        );
        var statusSignal = statusCalculator.calc(statusInput, today);

        // 사업 진척률
        List<Task> allTasks = taskRepo.findByProjectProjectIdOrderBySortOrderAsc(projectId);
        int progress = computeProjectProgress(allTasks);

        HomeMeta meta = new HomeMeta(accessChecker.canManage(projectId), accessChecker.canUnarchive(projectId),
            project.getOwnerDeptCode() == null ? null
                : deptRepo.findById(project.getOwnerDeptCode()).map(com.example.projtrack.auth.domain.Dept::getDeptName).orElse(null),
            project.getArchivedBy() == null ? null
                : userRepo.findById(project.getArchivedBy()).map(com.example.projtrack.auth.domain.AppUser::getDisplayName).orElse(null));
        return new ProjectHomeData(project, recentEvents, openIssueCount, nextMilestone, statusSignal, progress, meta);
    }

    // -------------------------------------------------------------------------
    // 반환 타입
    // -------------------------------------------------------------------------

    /** 사업 홈 요약 데이터. */
    public record ProjectHomeData(
        Project project,
        List<TimelineEvent> recentEvents,
        long openIssueCount,
        Milestone nextMilestone,
        ProjectStatusCalculator.StatusSignal statusSignal,
        int progress,
        HomeMeta meta
    ) {
        public ProjectHomeData(Project project, List<TimelineEvent> recentEvents, long openIssueCount, Milestone nextMilestone,
                               ProjectStatusCalculator.StatusSignal statusSignal, int progress) {
            this(project, recentEvents, openIssueCount, nextMilestone, statusSignal, progress,
                new HomeMeta(false, false, null, null));
        }
    }

    /** 사업 홈 화면 버튼·표시용: 관리(정보 수정·보관), 보관 해제(PMO), 주관 부서 이름, 보관한 사람 */
    public record HomeMeta(boolean canManage, boolean canUnarchive, String ownerDeptName, String archivedByName) {}

    /** 포트폴리오 목록 카드용 요약 데이터. masked면 project의 이름·ID와 상태 신호만 응답에 쓴다. */
    public record ProjectSummaryData(
        Project project,
        Integer progress,           // masked면 null
        Long openIssueCount,        // masked면 null
        ProjectStatusCalculator.StatusSignal statusSignal,
        Milestone nextMilestone,    // null 가능
        Obligation nextObligation,  // 정부사업의 가장 가까운 미완료 의무 일정 (기한 초과 포함), null 가능
        Integer evidenceMissing,    // 정부사업의 증빙 누락 건수, 사내 사업이면 null
        boolean masked
    ) {
        public ProjectSummaryData(Project project, int progress, long openIssueCount,
                                  ProjectStatusCalculator.StatusSignal statusSignal, Milestone nextMilestone) {
            this(project, progress, openIssueCount, statusSignal, nextMilestone, null, null, false);
        }

        /** 기밀 사업 마스킹 행: 상태만 남기고 사유(마일스톤·이슈 정보 포함 가능)는 비운다. */
        public static ProjectSummaryData masked(Project project, ProjectStatusCalculator.StatusSignal signal) {
            return new ProjectSummaryData(project, null, null,
                new ProjectStatusCalculator.StatusSignal(signal.status(), List.of()), null, null, null, true);
        }
    }

    // -------------------------------------------------------------------------
    // 내부 헬퍼
    // -------------------------------------------------------------------------

    private ProjectSummaryData buildSummaryData(Project p, LocalDate today) {
        Long projectId = p.getProjectId();

        // 진척률
        List<Task> allTasks = taskRepo.findByProjectProjectIdOrderBySortOrderAsc(projectId);
        int progress = computeProjectProgress(allTasks);

        // 열린 이슈 수
        long openIssueCount = issueRepo.countByProjectProjectIdAndStatusNot(projectId, "CLOSED");

        // 마일스톤
        List<Milestone> milestones =
            milestoneRepo.findByProjectProjectIdOrderByPlannedDateAsc(projectId);
        Milestone nextMilestone = milestones.stream()
            .filter(m -> !"DONE".equals(m.getStatus()))
            .filter(m -> m.getPlannedDate() != null && !m.getPlannedDate().isBefore(today))
            .findFirst().orElse(null);

        // 상태 신호
        List<Issue> openIssues = issueRepo.findByProjectProjectIdAndStatusNot(projectId, "CLOSED");
        LocalDate lastEventDate = eventRepo
            .findByProjectProjectIdOrderByEventDateDesc(projectId, PageRequest.of(0, 1))
            .stream().findFirst().map(TimelineEvent::getEventDate).orElse(null);

        var statusInput = new ProjectStatusCalculator.StatusInput(
            milestones.stream()
                .map(m -> new ProjectStatusCalculator.MilestoneInfo(m.getPlannedDate(), m.getStatus()))
                .toList(),
            openIssues.stream()
                .map(i -> new ProjectStatusCalculator.IssueInfo(i.getGrade(), i.getStatus(), i.getTargetDate()))
                .toList(),
            lastEventDate, (int) paymentRepo.countDelayed(projectId, today),
            (int) obligationRepo.countOverdue(projectId, today)
        );
        var statusSignal = statusCalculator.calc(statusInput, today);

        // 정부사업: 가장 가까운 미완료 의무 일정 (기한 초과 포함, 대시보드 D-n 배지·14일 이내 경고)
        Obligation nextObligation = !"GOV".equals(p.getType()) ? null
            : grantRepo.findByProjectId(projectId)
                .flatMap(g -> obligationRepo.findByGrantIdOrderByDeadlineAscObligationIdAsc(g.getGrantId()).stream()
                    .filter(o -> o.getDoneDate() == null).findFirst())
                .orElse(null);

        // 정부사업: 증빙 누락 건수 (상태 신호에는 넣지 않고 배지로만, V-5)
        var evidence = evidenceService.missingSummary(projectId);

        return new ProjectSummaryData(p, progress, openIssueCount, statusSignal, nextMilestone, nextObligation,
            evidence == null ? null : evidence.missing(), false);
    }

    /**
     * 사업 진척률 계산.
     * 공정 → 하위 Task 가중 평균 → 사업 가중 평균 (calc-rules 스킬 §1).
     */
    private int computeProjectProgress(List<Task> allTasks) {
        List<Task> processes = allTasks.stream()
            .filter(t -> t.getParent() == null).toList();
        Map<Long, List<Task>> subtasksByParent = allTasks.stream()
            .filter(t -> t.getParent() != null)
            .collect(Collectors.groupingBy(t -> t.getParent().getTaskId()));

        List<TaskCalculator.ProcessProgress> processProgressList = processes.stream()
            .map(proc -> {
                List<Task> subs = subtasksByParent.getOrDefault(proc.getTaskId(), List.of());
                List<TaskCalculator.TaskProgress> subtaskProgress = subs.stream()
                    .map(t -> new TaskCalculator.TaskProgress(
                        t.getTaskId(), t.getProgress(), t.getPlannedStart(), t.getPlannedEnd(), t.getStatus()))
                    .toList();
                int pProgress = subs.isEmpty()
                    ? proc.getProgress()
                    : taskCalc.calcProcessProgress(subtaskProgress);
                return new TaskCalculator.ProcessProgress(pProgress, proc.getPlannedStart(), proc.getPlannedEnd());
            })
            .toList();

        return taskCalc.calcProjectProgress(processProgressList);
    }
}
