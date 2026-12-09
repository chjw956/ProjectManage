package com.example.projtrack.history;

import com.example.projtrack.auth.CurrentUserProvider;
import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.collab.WatcherService;
import com.example.projtrack.history.domain.Issue;
import com.example.projtrack.history.dto.IssueResponse;
import com.example.projtrack.history.repository.IssueRepository;
import com.example.projtrack.notify.NotificationService;
import com.example.projtrack.project.member.ParticipantLookup;
import com.example.projtrack.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.*;

/**
 * 이슈·리스크 레지스터 (design 4.5, slice-collab-work §D).
 *
 * <ul>
 *   <li>등록·수정·상태 변경: 쓰기 권한(PM·참여자). 조회: 조회 권한</li>
 *   <li>등록 → ISSUE_OPENED (상급이면 중요도 2), 등급·목표일 변경 → ISSUE_UPDATED</li>
 *   <li>담당자: 첫 배정 사유 없음, 변경·해제 사유 필수 (Task와 같은 규칙, D-5)</li>
 *   <li>해결(CLOSED): 해결 내용 필수(S2-8) → ISSUE_RESOLVED / 재개: 사유 필수 → ISSUE_REOPENED</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class IssueService {

    private static final Map<String, Integer> GRADE_ORDER = Map.of("HIGH", 0, "MID", 1, "LOW", 2);
    private static final Map<String, String> GRADE_LABEL = Map.of("HIGH", "상", "MID", "중", "LOW", "하");

    /** 등급 높은 순 → 목표일 빠른 순(미정은 뒤) → 발생일 빠른 순 */
    static final Comparator<Issue> OPEN_ISSUE_ORDER =
        Comparator.<Issue>comparingInt(i -> GRADE_ORDER.getOrDefault(i.getGrade(), 99))
            .thenComparing(Issue::getTargetDate, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Issue::getOccurredAt, Comparator.nullsLast(Comparator.naturalOrder()));

    /** 해결된 이슈는 최근 해결 순 */
    static final Comparator<Issue> CLOSED_ISSUE_ORDER =
        Comparator.comparing(Issue::getResolvedAt, Comparator.nullsLast(Comparator.reverseOrder()));

    private final IssueRepository issueRepo;
    private final ProjectRepository projectRepo;
    private final ProjectAccessChecker accessChecker;
    private final Clock clock;
    private final HistoryRecorder recorder;
    private final ParticipantLookup participants;
    private final NotificationService notificationService;
    private final WatcherService watcherService;
    private final CurrentUserProvider currentUser;

    /** 열린 이슈(CLOSED 제외) — openIssueCount와 같은 기준 */
    public List<IssueResponse> listOpenIssues(Long projectId) {
        return list(projectId, "open");
    }

    /** filter: open(해결 전), closed(해결됨), all */
    public List<IssueResponse> list(Long projectId, String filter) {
        accessChecker.checkRead(projectId);
        if (!projectRepo.existsById(projectId)) {
            throw new NoSuchElementException("Project not found: " + projectId);
        }
        LocalDate today = LocalDate.now(clock);
        List<Issue> all = issueRepo.findByProjectProjectId(projectId);
        List<Issue> open = all.stream().filter(i -> !"CLOSED".equals(i.getStatus())).sorted(OPEN_ISSUE_ORDER).toList();
        List<Issue> closed = all.stream().filter(i -> "CLOSED".equals(i.getStatus())).sorted(CLOSED_ISSUE_ORDER).toList();
        List<Issue> result = switch (filter) {
            case "open" -> open;
            case "closed" -> closed;
            case "all" -> { var l = new ArrayList<>(open); l.addAll(closed); yield l; }
            default -> throw new IllegalArgumentException("지원하지 않는 status 값입니다: " + filter);
        };
        return result.stream().map(i -> toResponse(i, today)).toList();
    }

    public IssueResponse get(Long projectId, Long issueId) {
        accessChecker.checkRead(projectId);
        return toResponse(load(projectId, issueId), LocalDate.now(clock));
    }

    @Transactional
    public IssueResponse create(Long projectId, String title, String grade, Long assigneeUserId, String assignee,
                                LocalDate targetDate, String response) {
        accessChecker.checkWrite(projectId);
        LocalDate today = LocalDate.now(clock);
        Issue i = new Issue();
        i.setProject(projectRepo.getReferenceById(projectId));
        i.setTitle(title.strip());
        i.setGrade(grade);
        i.setOccurredAt(today);
        i.setTargetDate(targetDate);
        i.setResponse(blankToNull(response));
        if (assigneeUserId != null) {
            AppUser u = participants.requireActiveParticipant(projectId, assigneeUserId);
            i.setAssigneeUserId(u.getUserId());
            i.setAssignee(u.getDisplayName());
        } else {
            i.setAssignee(blankToNull(assignee));
        }
        issueRepo.saveAndFlush(i);

        recorder.record(projectId, "ISSUE_OPENED",
            "이슈 등록: " + i.getTitle() + " (" + GRADE_LABEL.get(grade) + ")",
            null, state(i), null, "ISSUE", i.getIssueId(),
            "HIGH".equals(grade) ? HistoryRecorder.IMPORTANCE_MAJOR : HistoryRecorder.IMPORTANCE_NORMAL);
        Long me = currentUserId();
        watcherService.add(projectId, "ISSUE", i.getIssueId(), me);
        notifyAssignee(projectId, i, me);
        return toResponse(i, today);
    }

    @Transactional
    public IssueResponse update(Long projectId, Long issueId, String title, String grade, LocalDate targetDate,
                                boolean clearTargetDate, String response, Long assigneeUserId, String assignee,
                                String reason) {
        accessChecker.checkWrite(projectId);
        Issue i = load(projectId, issueId);
        Map<String, Object> before = state(i);

        // 담당자 (Task와 같은 규칙)
        String oldName = i.getAssignee();
        Long oldUser = i.getAssigneeUserId();
        String newName = oldName;
        Long newUser = oldUser;
        if (assigneeUserId != null) {
            AppUser u = participants.requireActiveParticipant(projectId, assigneeUserId);
            newUser = u.getUserId();
            newName = u.getDisplayName();
        } else if (assignee != null) {
            newName = blankToNull(assignee);
            newUser = Objects.equals(newName, oldName) ? oldUser : null;
        }
        boolean assigneeChanged = !Objects.equals(oldName, newName) || !Objects.equals(oldUser, newUser);
        boolean firstAssignment = oldName == null && oldUser == null;
        if (assigneeChanged && !firstAssignment && (reason == null || reason.isBlank())) {
            throw new IllegalArgumentException("담당자 변경에는 사유가 필요합니다.");
        }

        String oldGrade = i.getGrade();
        LocalDate oldTarget = i.getTargetDate();
        if (title != null && !title.isBlank()) i.setTitle(title.strip());
        if (grade != null) i.setGrade(grade);
        if (clearTargetDate) i.setTargetDate(null);
        else if (targetDate != null) i.setTargetDate(targetDate);
        if (response != null) i.setResponse(blankToNull(response));
        i.setAssignee(newName);
        i.setAssigneeUserId(newUser);
        issueRepo.saveAndFlush(i);

        boolean gradeOrTargetChanged = !Objects.equals(oldGrade, i.getGrade()) || !Objects.equals(oldTarget, i.getTargetDate());
        if (gradeOrTargetChanged) {
            List<String> parts = new ArrayList<>();
            if (!Objects.equals(oldGrade, i.getGrade())) {
                parts.add("등급 " + GRADE_LABEL.get(oldGrade) + " → " + GRADE_LABEL.get(i.getGrade()));
            }
            if (!Objects.equals(oldTarget, i.getTargetDate())) {
                parts.add("목표일 " + (oldTarget == null ? "미정" : oldTarget) + " → "
                    + (i.getTargetDate() == null ? "미정" : i.getTargetDate()));
            }
            recorder.record(projectId, "ISSUE_UPDATED", "이슈 " + i.getTitle() + ": " + String.join(", ", parts),
                before, state(i), blankToNull(reason), "ISSUE", issueId);
        }
        if (assigneeChanged && !firstAssignment) {
            recorder.record(projectId, "MEMBER_CHANGED",
                "이슈 " + i.getTitle() + " 담당자: " + display(oldName) + " → " + display(newName),
                Map.of("assignee", display(oldName)), Map.of("assignee", display(newName)),
                reason.strip(), "ISSUE", issueId);
        }
        if (assigneeChanged) {
            notifyAssignee(projectId, i, currentUserId());
        }
        return toResponse(i, LocalDate.now(clock));
    }

    @Transactional
    public IssueResponse changeStatus(Long projectId, Long issueId, String status, String resolution, String reason) {
        accessChecker.checkWrite(projectId);
        Issue i = load(projectId, issueId);
        String old = i.getStatus();
        if (status.equals(old)) {
            return toResponse(i, LocalDate.now(clock));
        }
        Map<String, Object> before = state(i);
        LocalDate today = LocalDate.now(clock);
        int importance = "HIGH".equals(i.getGrade()) ? HistoryRecorder.IMPORTANCE_MAJOR : HistoryRecorder.IMPORTANCE_NORMAL;

        if ("CLOSED".equals(status)) {
            if (resolution == null || resolution.isBlank()) {
                throw new IllegalArgumentException("이슈를 해결하려면 해결 내용이 필요합니다.");
            }
            i.setStatus("CLOSED");
            i.setResolution(resolution.strip());
            i.setResolvedAt(today);
            issueRepo.saveAndFlush(i);
            recorder.record(projectId, "ISSUE_RESOLVED", "이슈 해결: " + i.getTitle(),
                before, state(i), i.getResolution(), "ISSUE", issueId, importance);
        } else if ("CLOSED".equals(old)) {
            if (reason == null || reason.isBlank()) {
                throw new IllegalArgumentException("해결된 이슈를 다시 열려면 사유가 필요합니다.");
            }
            i.setStatus(status);
            i.setResolvedAt(null);
            issueRepo.saveAndFlush(i);
            recorder.record(projectId, "ISSUE_REOPENED", "이슈 재개: " + i.getTitle(),
                before, state(i), reason.strip(), "ISSUE", issueId, importance);
        } else {
            // 등록 ↔ 대응 중: 진행 표시라 사유·이력 없이 바꾼다
            i.setStatus(status);
            issueRepo.saveAndFlush(i);
        }
        return toResponse(i, today);
    }

    // -------------------------------------------------------------------------

    private Issue load(Long projectId, Long issueId) {
        return issueRepo.findById(issueId)
            .filter(i -> i.getProject().getProjectId().equals(projectId))
            .orElseThrow(() -> new NoSuchElementException("Issue not found: " + issueId));
    }

    private void notifyAssignee(Long projectId, Issue i, Long me) {
        if (i.getAssigneeUserId() == null) return;
        watcherService.add(projectId, "ISSUE", i.getIssueId(), i.getAssigneeUserId());
        if (!i.getAssigneeUserId().equals(me)) {
            notificationService.send(List.of(i.getAssigneeUserId()), projectId, "ISSUE_ASSIGNED",
                "이슈 '" + i.getTitle() + "'의 담당자로 지정되었습니다."
                    + (i.getTargetDate() == null ? "" : " 목표일 " + i.getTargetDate()));
        }
    }

    private Long currentUserId() {
        return currentUser.currentAppUser().map(AppUser::getUserId).orElse(null);
    }

    private static Map<String, Object> state(Issue i) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", i.getTitle());
        m.put("grade", i.getGrade());
        m.put("status", i.getStatus());
        m.put("assignee", i.getAssignee());
        m.put("targetDate", i.getTargetDate() == null ? null : i.getTargetDate().toString());
        m.put("resolution", i.getResolution());
        return m;
    }

    private static IssueResponse toResponse(Issue i, LocalDate today) {
        boolean overdue = !"CLOSED".equals(i.getStatus()) && i.getTargetDate() != null && i.getTargetDate().isBefore(today);
        return new IssueResponse(
            i.getIssueId(), i.getTitle(), i.getGrade(), i.getStatus(), i.getAssignee(),
            i.getOccurredAt(), i.getTargetDate(), i.getResponse(), overdue,
            i.getAssigneeUserId(), i.getResolution(), i.getResolvedAt());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static String display(String s) {
        return s == null ? "미지정" : s;
    }
}
