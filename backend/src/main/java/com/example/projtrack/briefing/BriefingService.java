package com.example.projtrack.briefing;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.policy.UserContext;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.briefing.BriefingAssembler.DecisionIn;
import com.example.projtrack.briefing.BriefingAssembler.DocIn;
import com.example.projtrack.briefing.BriefingAssembler.EventIn;
import com.example.projtrack.briefing.BriefingAssembler.IssueIn;
import com.example.projtrack.briefing.BriefingAssembler.PersonIn;
import com.example.projtrack.briefing.domain.ProjectBriefing;
import com.example.projtrack.briefing.dto.BriefingDtos;
import com.example.projtrack.briefing.repository.ProjectBriefingRepository;
import com.example.projtrack.evidence.EvidenceCalculator;
import com.example.projtrack.evidence.EvidenceService;
import com.example.projtrack.gov.domain.GovGrant;
import com.example.projtrack.gov.domain.Obligation;
import com.example.projtrack.gov.repository.GovGrantRepository;
import com.example.projtrack.gov.repository.ObligationRepository;
import com.example.projtrack.history.HistoryRecorder;
import com.example.projtrack.history.domain.Decision;
import com.example.projtrack.history.domain.Issue;
import com.example.projtrack.history.domain.TimelineEvent;
import com.example.projtrack.history.repository.DecisionRepository;
import com.example.projtrack.history.repository.IssueRepository;
import com.example.projtrack.history.repository.TimelineEventRepository;
import com.example.projtrack.nas.repository.ProjectFolderRepository;
import com.example.projtrack.project.ProjectService;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.domain.ProjectMember;
import com.example.projtrack.project.repository.ProjectMemberRepository;
import com.example.projtrack.wbs.domain.Task;
import com.example.projtrack.wbs.repository.TaskRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * 온보딩 브리핑 F8 (slice-integration.md §C, 결정 I-3·I-4).
 * AI 없이 사업 기록을 규칙({@link BriefingAssembler})으로 모은다. 조회는 사업 조회 권한, 고정은 활성 PM.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BriefingService {

    static final int ACTIVITY_DAYS = 30;
    static final int HISTORY = 10;

    private final ProjectService projectService;
    private final ProjectAccessChecker accessChecker;
    private final BriefingAssembler assembler;
    private final TimelineEventRepository eventRepo;
    private final DecisionRepository decisionRepo;
    private final IssueRepository issueRepo;
    private final TaskRepository taskRepo;
    private final GovGrantRepository grantRepo;
    private final ObligationRepository obligationRepo;
    private final EvidenceService evidenceService;
    private final ProjectFolderRepository folderRepo;
    private final ProjectMemberRepository memberRepo;
    private final AppUserRepository userRepo;
    private final ProjectBriefingRepository briefingRepo;
    private final HistoryRecorder history;
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /** 화면: 고정본이 있으면 고정본(view=pinned 기본), {@code live}면 지금 자동본 */
    @Transactional(readOnly = true)
    public BriefingDtos.View view(Long projectId, boolean live) {
        BriefingDtos.Briefing current = build(projectId);   // 권한 검사 포함
        List<ProjectBriefing> pins = briefingRepo.findByProjectIdOrderByPinnedAtDescBriefingIdDesc(
            projectId, PageRequest.of(0, HISTORY));
        Map<Long, String> names = names(pins.stream().map(ProjectBriefing::getPinnedBy).toList());
        List<BriefingDtos.Pin> history = pins.stream().map(p -> pin(p, names)).toList();
        boolean canPin = accessChecker.isActivePm(projectId) && accessChecker.canWrite(projectId);
        if (pins.isEmpty()) {
            return new BriefingDtos.View(current, "LIVE", null, 0, canPin, history);
        }
        ProjectBriefing latest = pins.get(0);
        long changes = jdbc.queryForObject(
            "SELECT count(*) FROM timeline_event WHERE project_id = :p AND importance >= 1 AND created_at > :at",
            new MapSqlParameterSource("p", projectId).addValue("at", latest.getPinnedAt()), Long.class);
        if (live) {
            return new BriefingDtos.View(current, "LIVE", history.get(0), changes, canPin, history);
        }
        BriefingDtos.Briefing pinned = objectMapper.readValue(latest.getSnapshot(), BriefingDtos.Briefing.class);
        return new BriefingDtos.View(pinned, "PINNED", history.get(0), changes, canPin, history);
    }

    /** 지금 자동본 (연동 API·화면 공통). 사업 조회 권한 */
    @Transactional(readOnly = true)
    public BriefingDtos.Briefing build(Long projectId) {
        ProjectService.ProjectHomeData home = projectService.getHome(projectId);   // checkRead
        Project p = home.project();
        LocalDate today = LocalDate.now(clock);

        // 흐름: 주요 사건(중요도 2) 최신 N건 + 유효 결정
        List<TimelineEvent> major = eventRepo.findByProjectProjectIdAndImportanceGreaterThanEqualOrderByEventDateDescEventIdDesc(
            projectId, HistoryRecorder.IMPORTANCE_MAJOR, PageRequest.of(0, BriefingAssembler.EVENTS));
        long majorTotal = eventRepo.countByProjectProjectIdAndImportanceGreaterThanEqual(projectId, HistoryRecorder.IMPORTANCE_MAJOR);
        List<Decision> decisions = decisionRepo.findByProjectIdOrderByDecisionDateDescDecisionIdDesc(projectId);
        List<Issue> openIssues = issueRepo.findByProjectProjectIdAndStatusNot(projectId, "CLOSED");

        var result = assembler.assemble(new BriefingAssembler.Input(
            major.stream().map(e -> new EventIn(e.getEventId(), e.getEventDate(), e.getType(), e.getSummary())).toList(),
            decisions.stream().map(d -> new DecisionIn(d.getDecisionId(), d.getDecisionDate(), d.getContent(),
                d.getBackground(), d.getReason(), d.getDecider(), d.getStatus())).toList(),
            openIssues.stream().map(i -> new IssueIn(i.getIssueId(), i.getTitle(), i.getGrade(), i.getOccurredAt(),
                i.getTargetDate(), i.getAssignee())).toList(),
            documents(projectId, major, decisions, openIssues),
            people(projectId, today)), today);

        // 정부사업: 협약·다음 의무 일정·기한 초과·증빙 누락
        GovGrant grant = "GOV".equals(p.getType()) ? grantRepo.findByProjectId(projectId).orElse(null) : null;
        List<Obligation> obligations = grant == null ? List.of()
            : obligationRepo.findByGrantIdOrderByDeadlineAscObligationIdAsc(grant.getGrantId());
        Obligation nextObligation = obligations.stream().filter(o -> o.getDoneDate() == null).findFirst().orElse(null);
        int overdueObligations = (int) obligations.stream()
            .filter(o -> o.getDoneDate() == null && o.getDeadline().isBefore(today)).count();
        Integer evidenceMissing = null;
        if ("GOV".equals(p.getType())) {
            EvidenceCalculator.Summary s = evidenceService.missingSummary(projectId);
            evidenceMissing = s == null ? 0 : s.missing();
        }

        var signal = home.statusSignal();
        var m = home.nextMilestone();
        return new BriefingDtos.Briefing(
            today,
            new BriefingDtos.Overview(p.getProjectId(), p.getName(), p.getType(), p.getPhase(), p.getStartDate(),
                p.getEndDate(), p.getSummary(), home.meta().ownerDeptName(), p.getSecurityLevel(),
                grant == null ? null : new BriefingDtos.GrantInfo(grant.getTaskNo(), grant.getAgency(),
                    grant.getAgreementStart(), grant.getAgreementEnd())),
            new BriefingDtos.Status(signal.status(), signal.reasons(), home.progress(),
                m == null ? null : new BriefingDtos.NextMilestone(m.getName(), m.getPlannedDate(),
                    ChronoUnit.DAYS.between(m.getPlannedDate(), today)),
                nextObligation == null ? null : new BriefingDtos.NextObligation(nextObligation.getObligationId(),
                    nextObligation.getTitle(), nextObligation.getDeadline(),
                    ChronoUnit.DAYS.between(nextObligation.getDeadline(), today))),
            result.events().stream().map(e -> new BriefingDtos.Event(e.eventId(), e.date(), e.type(), e.summary())).toList(),
            majorTotal,
            result.decisions().stream().map(d -> new BriefingDtos.Decision(d.decisionId(), d.date(), d.content(),
                d.background(), d.reason(), d.decider())).toList(),
            result.validDecisionTotal(),
            new BriefingDtos.Open(
                result.issues().stream().map(i -> new BriefingDtos.Issue(i.issueId(), i.title(), i.grade(),
                    i.targetDate(), i.assignee(), i.overdue())).toList(),
                result.openIssueTotal(), overdueObligations, delayedTasks(projectId, today), evidenceMissing),
            result.documents().stream().map(d -> new BriefingDtos.Doc(d.documentId(), d.title(), d.source(),
                d.location(), d.refCount())).toList(),
            folderRepo.findByProjectProjectIdOrderBySortOrderAsc(projectId).stream()
                .map(f -> new BriefingDtos.Folder(f.getFolderId(), f.getLabel(), f.getNasPath())).toList(),
            result.people().stream().map(x -> new BriefingDtos.Person(x.userId(), x.name(), x.dept(), x.role(),
                x.recentActivity())).toList());
    }

    /** 검수 고정 (활성 PM, 보관 사업 불가). 타임라인 BRIEFING_PINNED */
    @Transactional
    public BriefingDtos.View pin(Long projectId, BriefingDtos.PinRequest req) {
        UserContext pm = accessChecker.checkActivePm(projectId);
        accessChecker.requireNotArchived(projectId);
        String note = req == null || req.note() == null || req.note().isBlank() ? null : req.note().strip();
        if (note != null && note.length() > 4000) {
            throw new IllegalArgumentException("메모는 4000자 이내로 입력하세요.");
        }
        BriefingDtos.Briefing current = build(projectId);
        ProjectBriefing b = new ProjectBriefing();
        b.setProjectId(projectId);
        b.setSnapshot(objectMapper.writeValueAsString(current));
        b.setNote(note);
        b.setPinnedBy(pm.userId());
        b.setPinnedAt(OffsetDateTime.now(clock));
        briefingRepo.save(b);
        history.record(projectId, "BRIEFING_PINNED", "온보딩 브리핑 고정", null, null,
            note == null ? null : firstLine(note), "BRIEFING", b.getBriefingId());
        log.info("브리핑 고정: projectId={} briefingId={} by={}", projectId, b.getBriefingId(), pm.username());
        return view(projectId, false);
    }

    // -------------------------------------------------------------------------

    /** 결정·주요 이벤트·열린 이슈에 연결된 문서 (대상마다 한 묶음) */
    private List<DocIn> documents(Long projectId, List<TimelineEvent> major, List<Decision> decisions, List<Issue> issues) {
        List<Long> events = ids(major.stream().map(TimelineEvent::getEventId).toList());
        List<Long> valid = ids(decisions.stream().filter(d -> "VALID".equals(d.getStatus())).map(Decision::getDecisionId).toList());
        List<Long> open = ids(issues.stream().map(Issue::getIssueId).toList());
        // 결정 이벤트에 붙은 문서도 결정의 근거로 함께 센다
        List<Long> decisionEvents = ids(decisions.stream().filter(d -> "VALID".equals(d.getStatus()))
            .map(Decision::getEventId).filter(Objects::nonNull).toList());
        return jdbc.query(
            "SELECT l.document_id, l.title, l.source, l.original_url, l.registered_at, count(*) AS refs"
                + " FROM document_ref r JOIN document_link l ON l.document_id = r.document_id"
                + " WHERE l.project_id = :p AND ("
                + "   (r.ref_type = 'EVENT' AND (r.ref_entity_id IN (:events) OR r.ref_entity_id IN (:decisionEvents)))"
                + "   OR (r.ref_type = 'DECISION' AND r.ref_entity_id IN (:decisions))"
                + "   OR (r.ref_type = 'ISSUE' AND r.ref_entity_id IN (:issues)))"
                + " GROUP BY l.document_id, l.title, l.source, l.original_url, l.registered_at",
            new MapSqlParameterSource("p", projectId).addValue("events", events).addValue("decisionEvents", decisionEvents)
                .addValue("decisions", valid).addValue("issues", open),
            (rs, n) -> new DocIn(rs.getLong("document_id"), rs.getString("title"), rs.getString("source"),
                rs.getString("original_url"), rs.getInt("refs"), rs.getObject("registered_at", LocalDate.class)));
    }

    /** 활성 참여자 + 최근 30일 타임라인 기록 수 (기록자 = 로그인 계정) */
    private List<PersonIn> people(Long projectId, LocalDate today) {
        List<ProjectMember> active = memberRepo.findByProjectProjectId(projectId).stream()
            .filter(m -> !m.getJoinedAt().isAfter(today) && (m.getLeftAt() == null || m.getLeftAt().isAfter(today)))
            .toList();
        if (active.isEmpty()) return List.of();
        Map<Long, AppUser> users = userRepo.findAllById(active.stream().map(ProjectMember::getUserId).collect(Collectors.toSet()))
            .stream().collect(Collectors.toMap(AppUser::getUserId, Function.identity()));
        Map<String, Integer> activity = new HashMap<>();
        jdbc.query("SELECT created_by, count(*) AS n FROM timeline_event WHERE project_id = :p AND created_at >= :since"
                + " GROUP BY created_by",
            new MapSqlParameterSource("p", projectId).addValue("since", OffsetDateTime.now(clock).minusDays(ACTIVITY_DAYS)),
            rs -> { activity.put(rs.getString("created_by"), rs.getInt("n")); });
        List<PersonIn> out = new ArrayList<>();
        for (ProjectMember m : active) {
            AppUser u = users.get(m.getUserId());
            if (u == null || !"ACTIVE".equals(u.getEmploymentStatus())) continue;
            out.add(new PersonIn(u.getUserId(), u.getDisplayName(), u.getDept(), m.getRole(),
                activity.getOrDefault(u.getUsername(), 0)));
        }
        return out;
    }

    /** 칸반 카드와 같은 기준: 세부 Task + 하위가 없는 공정 중 계획 종료일이 지났는데 미완료 */
    private int delayedTasks(Long projectId, LocalDate today) {
        List<Task> tasks = taskRepo.findByProjectProjectIdOrderBySortOrderAsc(projectId);
        Set<Long> parents = tasks.stream().filter(t -> t.getParent() != null).map(t -> t.getParent().getTaskId())
            .collect(Collectors.toSet());
        return (int) tasks.stream()
            .filter(t -> t.getParent() != null || !parents.contains(t.getTaskId()))
            .filter(t -> t.getPlannedEnd() != null && t.getPlannedEnd().isBefore(today) && !"DONE".equals(t.getStatus()))
            .count();
    }

    private Map<Long, String> names(List<Long> userIds) {
        if (userIds.isEmpty()) return Map.of();
        return userRepo.findAllById(Set.copyOf(userIds)).stream()
            .collect(Collectors.toMap(AppUser::getUserId, AppUser::getDisplayName));
    }

    private static BriefingDtos.Pin pin(ProjectBriefing b, Map<Long, String> names) {
        return new BriefingDtos.Pin(b.getBriefingId(), b.getPinnedAt(), names.get(b.getPinnedBy()), b.getNote());
    }

    private static List<Long> ids(List<Long> ids) {
        return ids.isEmpty() ? List.of(-1L) : ids;
    }

    private static String firstLine(String s) {
        String line = s.lines().findFirst().orElse("").strip();
        return line.length() > 200 ? line.substring(0, 200) : line;
    }

}
