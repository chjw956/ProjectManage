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
    private final Clock clock;

    public MyWorkResponse myWork() {
        UserContext me = accessChecker.requireActiveUser();
        LocalDate today = LocalDate.now(clock);
        List<ProjectMember> active = memberRepo.findActiveByUserId(me.userId(), today);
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

        return new MyWorkResponse(assigned, dueSoon, risks);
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
