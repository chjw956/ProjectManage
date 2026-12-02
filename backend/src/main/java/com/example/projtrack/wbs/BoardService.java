package com.example.projtrack.wbs;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.collab.repository.CommentRepository;
import com.example.projtrack.collab.repository.DocumentRefRepository;
import com.example.projtrack.wbs.domain.Task;
import com.example.projtrack.wbs.dto.BoardResponse;
import com.example.projtrack.wbs.repository.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 칸반 보드 (slice-collab-work §B). WBS·간트와 같은 task 데이터를 쓴다.
 * 완료 열은 최근 14일에 완료된 카드만 (결정 S2-2), includeAllDone이면 전체.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BoardService {

    static final int DONE_VISIBLE_DAYS = 14;

    private final ProjectAccessChecker accessChecker;
    private final TaskRepository taskRepo;
    private final TaskCalculator taskCalculator;
    private final CommentRepository commentRepo;
    private final DocumentRefRepository refRepo;
    private final Clock clock;

    public BoardResponse board(Long projectId, boolean includeAllDone) {
        accessChecker.checkRead(projectId);
        LocalDate today = LocalDate.now(clock);
        List<Task> all = taskRepo.findByProjectProjectIdOrderBySortOrderAsc(projectId);
        Set<Long> parentsWithChildren = all.stream()
            .filter(t -> t.getParent() != null).map(t -> t.getParent().getTaskId()).collect(Collectors.toSet());
        List<Task> cards = all.stream()
            .filter(t -> t.getParent() != null || !parentsWithChildren.contains(t.getTaskId()))
            .toList();

        int hidden = 0;
        List<Task> visible = new ArrayList<>();
        for (Task t : cards) {
            boolean oldDone = "DONE".equals(t.getStatus()) && t.getActualEnd() != null
                && t.getActualEnd().isBefore(today.minusDays(DONE_VISIBLE_DAYS));
            if (oldDone && !includeAllDone) hidden++;
            else visible.add(t);
        }

        List<Long> ids = visible.stream().map(Task::getTaskId).toList();
        Map<Long, Long> comments = ids.isEmpty() ? Map.of() : toMap(commentRepo.countByTargets("TASK", ids));
        Map<Long, Long> attachments = ids.isEmpty() ? Map.of() : toMap(refRepo.countByTargets("TASK", ids));

        return new BoardResponse(visible.stream().map(t -> {
            boolean delayed = taskCalculator.isDelayed(new TaskCalculator.TaskProgress(
                t.getTaskId(), t.getProgress(), t.getPlannedStart(), t.getPlannedEnd(), t.getStatus()), today);
            Long dDay = t.getPlannedEnd() == null ? null : ChronoUnit.DAYS.between(t.getPlannedEnd(), today);
            return new BoardResponse.Card(t.getTaskId(),
                t.getParent() == null ? null : t.getParent().getTaskId(),
                t.getParent() == null ? null : t.getParent().getName(),
                t.getName(), t.getStatus(), t.getPriority(), t.getProgress(),
                t.getAssigneeUserId(), t.getAssignee(),
                t.getPlannedStart(), t.getPlannedEnd(), t.getActualEnd(), dDay, delayed,
                comments.getOrDefault(t.getTaskId(), 0L), attachments.getOrDefault(t.getTaskId(), 0L));
        }).toList(), hidden);
    }

    private static Map<Long, Long> toMap(List<Object[]> rows) {
        Map<Long, Long> m = new HashMap<>();
        for (Object[] r : rows) m.put(((Number) r[0]).longValue(), ((Number) r[1]).longValue());
        return m;
    }
}
