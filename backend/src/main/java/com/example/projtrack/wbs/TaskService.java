package com.example.projtrack.wbs;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.history.HistoryRecorder;
import com.example.projtrack.project.repository.ProjectRepository;
import com.example.projtrack.wbs.domain.Task;
import com.example.projtrack.wbs.repository.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import com.example.projtrack.auth.domain.AppUser;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class TaskService {

    private final TaskRepository taskRepo;
    private final ProjectRepository projectRepo;
    private final HistoryRecorder recorder;
    private final ProjectAccessChecker accessChecker;
    private final Clock clock;
    private final com.example.projtrack.project.repository.ProjectMemberRepository memberRepo;
    private final com.example.projtrack.auth.repository.AppUserRepository userRepo;
    private final com.example.projtrack.auth.CurrentUserProvider currentUser;
    private final com.example.projtrack.notify.NotificationService notificationService;
    private final com.example.projtrack.collab.CollabCleanup collabCleanup;
    private final com.example.projtrack.collab.WatcherService watcherService;

    // -------------------------------------------------------------------------
    // 조회
    // -------------------------------------------------------------------------

    /**
     * 사업의 공정 트리를 반환한다. 각 공정에 하위 세부 Task 목록이 포함된다.
     * 사업 전체 Task를 1회 조회 후 Java에서 그룹핑하여 N+1 문제를 방지한다.
     */
    public List<TaskNode> getTaskTree(Long projectId) {
        accessChecker.checkRead(projectId);
        List<Task> all = taskRepo.findByProjectProjectIdOrderBySortOrderAsc(projectId);
        List<Task> processes = all.stream().filter(t -> t.getParent() == null).toList();
        Map<Long, List<Task>> subtasksByParent = all.stream()
            .filter(t -> t.getParent() != null)
            .collect(Collectors.groupingBy(t -> t.getParent().getTaskId()));
        return processes.stream()
            .map(p -> new TaskNode(p, subtasksByParent.getOrDefault(p.getTaskId(), List.of())))
            .toList();
    }

    // -------------------------------------------------------------------------
    // 생성
    // -------------------------------------------------------------------------

    @Transactional
    public Task createProcess(Long projectId, String name, String dept, String assignee,
                              LocalDate plannedStart, LocalDate plannedEnd) {
        validatePeriod(plannedStart, plannedEnd);
        accessChecker.checkWrite(projectId);
        Task task = new Task();
        task.setProject(projectRepo.getReferenceById(projectId));
        task.setName(name);
        task.setDept(dept);
        task.setAssignee(assignee);
        task.setPlannedStart(plannedStart);
        task.setPlannedEnd(plannedEnd);
        task.setSortOrder(taskRepo.findMaxSortOrderForProcesses(projectId) + 1);
        return taskRepo.save(task);
    }

    @Transactional
    public Task createSubTask(Long projectId, Long parentId, String name, String dept,
                              String assignee, LocalDate plannedStart, LocalDate plannedEnd) {
        validatePeriod(plannedStart, plannedEnd);
        accessChecker.checkWrite(projectId);
        Task parent = taskRepo.findById(parentId)
            .filter(t -> t.getProject().getProjectId().equals(projectId))
            .orElseThrow(() -> new NoSuchElementException("Process not found: " + parentId));
        Task task = new Task();
        task.setProject(projectRepo.getReferenceById(projectId));
        task.setParent(parent);
        task.setName(name);
        task.setDept(dept);
        task.setAssignee(assignee);
        task.setPlannedStart(plannedStart);
        task.setPlannedEnd(plannedEnd);
        task.setSortOrder(taskRepo.findMaxSortOrderForSubtasks(parentId) + 1);
        return taskRepo.save(task);
    }

    // -------------------------------------------------------------------------
    // 수정 — 이력 없음
    // -------------------------------------------------------------------------

    /** 담당자를 문자열로만 다루는 기존 호출용 (외부 인력) */
    @Transactional
    public Task updateTask(Long projectId, Long taskId,
                           String name, String dept, String assignee, String reason) {
        return updateTask(projectId, taskId, name, dept, assignee, null, reason);
    }

    /**
     * 기본 정보 수정. 이름·부서는 사유 없이 바꾼다.
     *
     * <ul>
     *   <li>담당자: {@code assigneeUserId}(사업 활성 참여자)를 지정하면 표시 이름도 함께 채운다.
     *       외부 인력은 {@code assignee} 문자열로만 지정한다. 빈 문자열은 "지정 안 함"</li>
     *   <li><b>첫 배정</b>(미지정 → 담당자)은 사유 없이 배정 알림만 보낸다 (결정 D-5)</li>
     *   <li><b>담당 변경·해제</b>는 사유 필수 + {@code MEMBER_CHANGED} 이벤트 (history-logging 스킬)</li>
     * </ul>
     */
    @Transactional
    public Task updateTask(Long projectId, Long taskId,
                           String name, String dept, String assignee, Long assigneeUserId, String reason) {
        return updateTask(projectId, taskId, name, dept, assignee, assigneeUserId, null, reason);
    }

    /**
     * @param priority 우선순위 HIGH·MID·LOW, 빈 문자열이면 해제, null이면 유지. 바꿔도 이력을 남기지 않는다
     */
    @Transactional
    public Task updateTask(Long projectId, Long taskId, String name, String dept, String assignee,
                           Long assigneeUserId, String priority, String reason) {
        if (priority != null && !priority.isBlank() && !Set.of("HIGH", "MID", "LOW").contains(priority)) {
            throw new IllegalArgumentException("우선순위는 HIGH·MID·LOW 중 하나입니다: " + priority);
        }
        accessChecker.checkWrite(projectId);
        Task task = loadTask(projectId, taskId);

        String oldAssignee = task.getAssignee();
        Long oldUserId = task.getAssigneeUserId();
        String newAssignee = oldAssignee;
        Long newUserId = oldUserId;
        if (assigneeUserId != null) {
            AppUser user = activeParticipant(projectId, assigneeUserId);
            newUserId = user.getUserId();
            newAssignee = user.getDisplayName();
        } else if (assignee != null) {
            newAssignee = blankToNull(assignee);
            // 같은 이름을 다시 보내면 사용자 연결을 유지하고, 다른 이름(외부 인력)이면 연결을 끊는다
            newUserId = Objects.equals(newAssignee, oldAssignee) ? oldUserId : null;
        }

        boolean changed = !Objects.equals(oldAssignee, newAssignee) || !Objects.equals(oldUserId, newUserId);
        boolean firstAssignment = oldAssignee == null && oldUserId == null;
        if (changed && !firstAssignment && (reason == null || reason.isBlank())) {
            throw new IllegalArgumentException("담당자 변경에는 사유가 필요합니다.");
        }

        if (name != null && !name.isBlank()) task.setName(name.strip());
        if (dept != null)                    task.setDept(blankToNull(dept));
        task.setAssignee(newAssignee);
        task.setAssigneeUserId(newUserId);
        if (priority != null) task.setPriority(blankToNull(priority));
        taskRepo.save(task);

        if (changed && !firstAssignment) {
            recorder.record(projectId, "MEMBER_CHANGED",
                task.getName() + " 담당자: " + display(oldAssignee) + " → " + display(newAssignee),
                assigneeState(oldAssignee, oldUserId), assigneeState(newAssignee, newUserId),
                reason, "TASK", taskId);
        }
        if (changed && newUserId != null) {
            watcherService.add(projectId, "TASK", taskId, newUserId);   // 담당자는 자동으로 관찰자
        }
        if (changed && newUserId != null && !newUserId.equals(currentUserId())) {
            notificationService.send(List.of(newUserId), projectId, "TASK_ASSIGNED",
                "'" + task.getName() + "' 업무의 담당자로 지정되었습니다."
                    + (task.getPlannedEnd() == null ? "" : " 마감 " + task.getPlannedEnd()));
        }
        return task;
    }

    /** 그 사업의 활성 참여자인 재직 사용자만 담당자로 지정할 수 있다 */
    private AppUser activeParticipant(Long projectId, Long userId) {
        boolean member = memberRepo.findActiveByUserId(userId, LocalDate.now(clock)).stream()
            .anyMatch(m -> m.getProject().getProjectId().equals(projectId));
        AppUser user = userRepo.findById(userId).orElse(null);
        if (!member || user == null || !"ACTIVE".equals(user.getEmploymentStatus())) {
            throw new IllegalArgumentException("그 사업의 활성 참여자만 담당자로 지정할 수 있습니다.");
        }
        return user;
    }

    private Long currentUserId() {
        return currentUser.currentAppUser().map(AppUser::getUserId).orElse(null);
    }

    private static Map<String, Object> assigneeState(String name, Long userId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("assignee", name);
        m.put("assigneeUserId", userId);
        return m;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static String display(String s) {
        return s == null ? "미지정" : s;
    }

    /** 계획 기간 검증: 종료일이 시작일보다 앞설 수 없다 (400). */
    private static void validatePeriod(LocalDate start, LocalDate end) {
        if (start != null && end != null && end.isBefore(start)) {
            throw new IllegalArgumentException("종료일은 시작일 이후여야 합니다.");
        }
    }

    // -------------------------------------------------------------------------
    // 수정 — 이력 기록
    // -------------------------------------------------------------------------

    /** 진행률 변경. 같은 값이면 이벤트를 생성하지 않는다 (HistoryRecorder가 처리). */
    @Transactional
    public Task updateProgress(Long projectId, Long taskId, int progress, String reason) {
        accessChecker.checkWrite(projectId);
        Task task = loadTask(projectId, taskId);
        int before = task.getProgress();
        task.setProgress(progress);
        taskRepo.save(task);
        recorder.record(projectId, "PROGRESS_UPDATED",
            task.getName() + " 진행률 " + before + "% → " + progress + "%",
            Map.of("progress", before), Map.of("progress", progress),
            reason, "TASK", taskId);
        return task;
    }

    /** 계획 일정 변경. 사유 필수 (history-logging 스킬). */
    @Transactional
    public Task changeSchedule(Long projectId, Long taskId,
                               LocalDate plannedStart, LocalDate plannedEnd, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("일정 변경에는 사유가 필요합니다.");
        }
        validatePeriod(plannedStart, plannedEnd);
        accessChecker.checkWrite(projectId);
        Task task = loadTask(projectId, taskId);
        var before = new ScheduleSnapshot(task.getPlannedStart(), task.getPlannedEnd());
        task.setPlannedStart(plannedStart);
        task.setPlannedEnd(plannedEnd);
        taskRepo.save(task);
        recorder.record(projectId, "SCHEDULE_CHANGED",
            task.getName() + " 계획 일정 변경",
            before, new ScheduleSnapshot(plannedStart, plannedEnd),
            reason, "TASK", taskId);
        return task;
    }

    /** 실제 시작·종료일 변경. 사유 선택 (보완 4). */
    @Transactional
    public Task changeActualDates(Long projectId, Long taskId,
                                  LocalDate actualStart, LocalDate actualEnd, String reason) {
        accessChecker.checkWrite(projectId);
        Task task = loadTask(projectId, taskId);
        var before = new ActualDatesSnapshot(task.getActualStart(), task.getActualEnd());
        task.setActualStart(actualStart);
        task.setActualEnd(actualEnd);
        taskRepo.save(task);
        recorder.record(projectId, "ACTUAL_DATE_CHANGED",
            task.getName() + " 실제 일정 변경",
            before, new ActualDatesSnapshot(actualStart, actualEnd),
            reason, "TASK", taskId);
        return task;
    }

    /**
     * 상태 변경.
     * <ul>
     *   <li>DONE: 사유 불필요, actualEnd 자동 입력, progress = 100</li>
     *   <li>그 외: 사유 필수</li>
     *   <li>IN_PROGRESS: actualStart 자동 입력 (비어 있으면)</li>
     * </ul>
     */
    @Transactional
    public Task changeStatus(Long projectId, Long taskId, String newStatus, String reason) {
        Integer to = STATUS_ORDER.get(newStatus);
        if (to == null) {
            throw new IllegalArgumentException("알 수 없는 상태입니다: " + newStatus
                + " (예정·진행중·검토·완료만 저장한다. 지연은 계산 값)");
        }
        accessChecker.checkWrite(projectId);
        Task task = loadTask(projectId, taskId);
        String oldStatus = task.getStatus();
        if (newStatus.equals(oldStatus)) {
            return task;
        }
        // 정방향(건너뛰기 포함)은 사유 없이, 되돌림은 사유 필수 (결정 D-5)
        boolean rollback = to < STATUS_ORDER.getOrDefault(oldStatus, 0);
        if (rollback && (reason == null || reason.isBlank())) {
            throw new IllegalArgumentException("상태를 되돌리려면 사유가 필요합니다.");
        }
        var before = new StatusSnapshot(
            task.getStatus(), task.getProgress(), task.getActualStart(), task.getActualEnd());

        task.setStatus(newStatus);
        LocalDate today = LocalDate.now(clock);
        if (to >= STATUS_ORDER.get("IN_PROGRESS") && task.getActualStart() == null) {
            task.setActualStart(today);
        }
        if ("DONE".equals(newStatus)) {
            if (task.getActualEnd() == null) task.setActualEnd(today);
            task.setProgress(100);
        } else if (rollback && "DONE".equals(oldStatus)) {
            task.setActualEnd(null);    // 완료를 되돌리면 실제 종료일도 비운다
        }
        taskRepo.save(task);

        recorder.record(projectId, "STATUS_CHANGED",
            task.getName() + " 상태 " + statusLabel(oldStatus) + " → " + statusLabel(newStatus),
            before,
            new StatusSnapshot(task.getStatus(), task.getProgress(),
                               task.getActualStart(), task.getActualEnd()),
            rollback ? reason.strip() : blankToNull(reason), "TASK", taskId,
            rollback ? HistoryRecorder.IMPORTANCE_NORMAL : HistoryRecorder.IMPORTANCE_ROUTINE);
        return task;
    }

    /** 업무 카드 상태 순서. 지연은 저장 상태가 아니다 */
    static final Map<String, Integer> STATUS_ORDER = Map.of("PENDING", 0, "IN_PROGRESS", 1, "REVIEW", 2, "DONE", 3);

    private static String statusLabel(String s) {
        return switch (s == null ? "" : s) {
            case "PENDING" -> "예정";
            case "IN_PROGRESS" -> "진행중";
            case "REVIEW" -> "검토";
            case "DONE" -> "완료";
            default -> s;
        };
    }

    // -------------------------------------------------------------------------
    // 순서 변경 — 이력 없음
    // -------------------------------------------------------------------------

    /**
     * 같은 공정(parentId) 내에서 sort_order를 일괄 변경한다.
     * parentId == null 이면 최상위 공정 간 순서 변경.
     * 다른 공정의 Task가 섞이면 예외를 던진다.
     */
    @Transactional
    public void reorder(Long projectId, Long parentId, List<TaskOrder> orders) {
        accessChecker.checkWrite(projectId);
        if (orders.isEmpty()) return;

        Set<Long> taskIds = orders.stream().map(TaskOrder::taskId).collect(Collectors.toSet());
        List<Task> tasks = taskRepo.findAllById(taskIds);

        for (Task t : tasks) {
            if (!t.getProject().getProjectId().equals(projectId)) {
                throw new IllegalArgumentException(
                    "Task " + t.getTaskId() + "은 해당 사업 소속이 아닙니다.");
            }
            Long taskParentId = t.getParent() == null ? null : t.getParent().getTaskId();
            if (!Objects.equals(taskParentId, parentId)) {
                throw new IllegalArgumentException(
                    "Task " + t.getTaskId() + "은 지정한 공정 소속이 아닙니다.");
            }
        }

        Map<Long, Task> taskMap = tasks.stream()
            .collect(Collectors.toMap(Task::getTaskId, t -> t));
        for (TaskOrder order : orders) {
            Task t = taskMap.get(order.taskId());
            if (t != null) {
                t.setSortOrder(order.sortOrder());
            }
        }
        taskRepo.saveAll(taskMap.values());
    }

    // -------------------------------------------------------------------------
    // 삭제
    // -------------------------------------------------------------------------

    /**
     * Task 삭제. 사유 필수 (보완 5).
     * 공정(parent = null) 삭제 시 하위 세부 Task도 함께 삭제한다.
     * TASK_DELETED 이벤트는 최상위 Task에 대해 1건만 기록한다.
     */
    @Transactional
    public void deleteTask(Long projectId, Long taskId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("삭제에는 사유가 필요합니다.");
        }
        accessChecker.checkWrite(projectId);
        Task task = loadTask(projectId, taskId);

        List<Long> removedIds = new java.util.ArrayList<>(List.of(taskId));
        if (task.getParent() == null) {
            List<Task> subtasks =
                taskRepo.findByParentTaskIdOrderBySortOrderAsc(taskId);
            subtasks.forEach(t -> removedIds.add(t.getTaskId()));
            taskRepo.deleteAll(subtasks);
        }
        taskRepo.delete(task);
        // 업무 카드의 댓글·관찰자·첨부 연결도 함께 정리 (대상은 외래 키로 묶이지 않음)
        collabCleanup.forTargets("TASK", removedIds);

        recorder.record(projectId, "TASK_DELETED",
            task.getName() + " 삭제",
            Map.of("name", task.getName(), "taskId", taskId), null,
            reason, "TASK", taskId);
    }

    // -------------------------------------------------------------------------
    // 반환 / 커맨드 타입
    // -------------------------------------------------------------------------

    /** 공정 + 하위 세부 Task 목록 */
    public record TaskNode(Task process, List<Task> subtasks) {}

    /** reorder 요청 항목 */
    public record TaskOrder(Long taskId, int sortOrder) {}

    // -------------------------------------------------------------------------
    // 내부 스냅숏 레코드 (HistoryRecorder before/after 직렬화용)
    // -------------------------------------------------------------------------

    private record ScheduleSnapshot(LocalDate plannedStart, LocalDate plannedEnd) {}
    private record ActualDatesSnapshot(LocalDate actualStart, LocalDate actualEnd) {}
    private record StatusSnapshot(
        String status, int progress, LocalDate actualStart, LocalDate actualEnd) {}

    // -------------------------------------------------------------------------

    private Task loadTask(Long projectId, Long taskId) {
        return taskRepo.findById(taskId)
            .filter(t -> t.getProject().getProjectId().equals(projectId))
            .orElseThrow(() -> new NoSuchElementException("Task not found: " + taskId));
    }
}
