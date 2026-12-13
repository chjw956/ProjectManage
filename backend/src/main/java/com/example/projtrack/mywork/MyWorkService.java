package com.example.projtrack.mywork;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.policy.UserContext;
import com.example.projtrack.mywork.MyWorkResponse.PmRisk;
import com.example.projtrack.mywork.MyWorkResponse.WorkItem;
import com.example.projtrack.project.ProjectService;
import com.example.projtrack.project.domain.ProjectMember;
import com.example.projtrack.project.repository.ProjectMemberRepository;
import com.example.projtrack.wbs.TaskCalculator;
import com.example.projtrack.wbs.domain.Task;
import com.example.projtrack.wbs.repository.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 내 업무 (design 4.15, docs/plans/slice-collab-base.md §G).
 * 내가 활성 참여 중인 사업의 업무만 보여 준다 (참여가 끝난 사업의 배정은 제외).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MyWorkService {

    static final int DUE_SOON_DAYS = 7;

    private final ProjectAccessChecker accessChecker;
    private final ProjectMemberRepository memberRepo;
    private final TaskRepository taskRepo;
    private final TaskCalculator taskCalculator;
    private final ProjectService projectService;
    private final com.example.projtrack.collab.repository.CommentRepository commentRepo;
    private final com.example.projtrack.collab.TargetResolver targets;
    private final com.example.projtrack.project.repository.ProjectRepository projectRepo;
    private final com.example.projtrack.auth.repository.AppUserRepository userRepo;
    private final Clock clock;

    public MyWorkResponse myWork() {
        UserContext me = accessChecker.requireActiveUser();
        LocalDate today = LocalDate.now(clock);
        List<ProjectMember> active = memberRepo.findActiveByUserId(me.userId(), today);
        // 보관(종료) 사업의 업무는 내 업무에 띄우지 않는다 (slice-admin.md A-2)
        active = active.stream().filter(m -> !m.getProject().isArchived()).toList();
        Set<Long> myProjects = active.stream().map(m -> m.getProject().getProjectId()).collect(Collectors.toSet());

        List<WorkItem> assigned = taskRepo.findOpenSubtasksAssignedTo(me.userId()).stream()
            .filter(t -> myProjects.contains(t.getProject().getProjectId()))
            .map(t -> toItem(t, today))
            .sorted(Comparator.comparing(WorkItem::delayed).reversed()
                .thenComparing(WorkItem::dueDate, Comparator.nullsLast(Comparator.naturalOrder())))
            .toList();

        List<WorkItem> dueSoon = assigned.stream()
            .filter(w -> w.delayed() || (w.dDay() != null && w.dDay() <= 0 && w.dDay() >= -DUE_SOON_DAYS))
            .toList();

        Set<Long> pmProjects = active.stream().filter(m -> "PM".equals(m.getRole()))
            .map(m -> m.getProject().getProjectId()).collect(Collectors.toSet());
        List<PmRisk> risks = pmProjects.isEmpty() ? List.of() : projectService.listProjectSummaries().stream()
            .filter(d -> pmProjects.contains(d.project().getProjectId()))
            .filter(d -> !"NORMAL".equals(d.statusSignal().status()))
            .map(d -> new PmRisk(d.project().getProjectId(), d.project().getName(),
                d.statusSignal().status(), d.statusSignal().reasons()))
            .sorted(Comparator.comparing((PmRisk r) -> "DANGER".equals(r.status())).reversed())
            .toList();

        return new MyWorkResponse(assigned, dueSoon, risks, mentions(me));
    }

    static final int MENTION_DAYS = 14;

    /** 최근 14일 나를 멘션한 댓글. 그 사이 권한을 잃은 사업의 글은 빼고 보여 준다 */
    private List<MyWorkResponse.MentionItem> mentions(UserContext me) {
        var since = java.time.OffsetDateTime.now(clock).minusDays(MENTION_DAYS);
        var comments = commentRepo.findMentioning(me.userId(), since);
        java.util.Map<Long, Boolean> readable = new java.util.HashMap<>();
        java.util.Map<Long, String> projectNames = new java.util.HashMap<>();
        java.util.List<MyWorkResponse.MentionItem> items = new java.util.ArrayList<>();
        for (var c : comments) {
            boolean ok = readable.computeIfAbsent(c.getProjectId(), pid -> accessChecker.canRead(me, pid));
            if (!ok) continue;
            String projectName = projectNames.computeIfAbsent(c.getProjectId(),
                pid -> projectRepo.findById(pid).map(p -> p.getName()).orElse(""));
            String author = userRepo.findById(c.getAuthorUserId()).map(u -> u.getDisplayName()).orElse("");
            String body = c.getBody().replaceAll("\\s+", " ").strip();
            items.add(new MyWorkResponse.MentionItem(c.getCommentId(), c.getProjectId(), projectName,
                c.getTargetType(), c.getTargetId(), targets.nameOf(c.getTargetType(), c.getTargetId()), author,
                body.length() > 80 ? body.substring(0, 80) + "…" : body, c.getCreatedAt()));
        }
        return items;
    }

    private WorkItem toItem(Task t, LocalDate today) {
        boolean delayed = taskCalculator.isDelayed(new TaskCalculator.TaskProgress(
            t.getTaskId(), t.getProgress(), t.getPlannedStart(), t.getPlannedEnd(), t.getStatus()), today);
        // 프로젝트 공통 D-day 규칙: 음수 = 남은 일수, 양수 = 지난 일수 (docs/api.md 마일스톤 dDay와 같음)
        Long dDay = t.getPlannedEnd() == null ? null : ChronoUnit.DAYS.between(t.getPlannedEnd(), today);
        return new WorkItem(t.getTaskId(), t.getProject().getProjectId(), t.getProject().getName(),
            t.getParent() == null ? null : t.getParent().getName(), t.getName(),
            t.getStatus(), t.getProgress(), t.getPlannedEnd(), dDay, delayed);
    }
}
