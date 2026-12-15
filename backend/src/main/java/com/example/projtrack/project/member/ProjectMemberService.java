package com.example.projtrack.project.member;

import com.example.projtrack.auth.AffiliationLookup;
import com.example.projtrack.auth.dto.AffiliationResponse;
import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.history.HistoryRecorder;
import com.example.projtrack.notify.NotificationService;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.domain.ProjectMember;
import com.example.projtrack.project.member.MemberDtos.MemberResponse;
import com.example.projtrack.project.member.MemberDtos.UserSummary;
import com.example.projtrack.project.repository.ProjectMemberRepository;
import com.example.projtrack.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.*;

/**
 * 참여자 관리 (docs/plans/slice-collab-base.md §D, design 4.12).
 *
 * <ul>
 *   <li>관리 권한: 활성 PM 또는 PMO(기밀 제외). PMO 관리는 감사 로그</li>
 *   <li>추가는 사유 선택(S1-3), 역할 변경·이탈은 사유 필수. 모두 타임라인 MEMBER_CHANGED</li>
 *   <li>활성 PM이 1명뿐이면 그 PM을 바꾸거나 내보낼 수 없다 (S1-4)</li>
 *   <li>행은 지우지 않고 이탈일로 끝낸다 (누가 언제 담당했는지 추적)</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Transactional
public class ProjectMemberService {

    private static final int SEARCH_LIMIT = 20;

    private final ProjectAccessChecker accessChecker;
    private final ProjectRepository projectRepo;
    private final ProjectMemberRepository memberRepo;
    private final AppUserRepository userRepo;
    private final AffiliationLookup affiliationLookup;
    private final HistoryRecorder recorder;
    private final NotificationService notificationService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<MemberResponse> list(Long projectId) {
        accessChecker.checkRead(projectId);
        LocalDate today = LocalDate.now(clock);
        List<ProjectMember> members = memberRepo.findByProjectProjectId(projectId);
        Map<Long, AppUser> users = usersOf(members);
        var affs = affiliationLookup.ofUsers(users.keySet());
        return members.stream()
            .map(m -> toResponse(m, users.get(m.getUserId()), today, affs.getOrDefault(m.getUserId(), List.of())))
            .sorted(Comparator.comparing(MemberResponse::active).reversed()
                .thenComparing(r -> roleOrder(r.role()))
                .thenComparing(MemberResponse::joinedAt))
            .toList();
    }

    public MemberResponse add(Long projectId, Long userId, String role, LocalDate joinedAt, String reason) {
        accessChecker.checkManage(projectId);
        Project project = projectRepo.findById(projectId)
            .orElseThrow(() -> new NoSuchElementException("Project not found: " + projectId));
        AppUser user = userRepo.findById(userId)
            .orElseThrow(() -> new IllegalArgumentException("등록되지 않은 사용자입니다: " + userId));
        if (!"ACTIVE".equals(user.getEmploymentStatus())) {
            throw new IllegalArgumentException("재직 중인 사용자만 참여자로 추가할 수 있습니다.");
        }
        LocalDate today = LocalDate.now(clock);
        boolean duplicate = memberRepo.findByProjectProjectIdAndUserId(projectId, userId).stream()
            .anyMatch(m -> m.getRole().equals(role) && (m.getLeftAt() == null || m.getLeftAt().isAfter(today)));
        if (duplicate) {
            throw new IllegalArgumentException(user.getDisplayName() + "님은 이미 " + role + "(으)로 참여 중입니다.");
        }

        ProjectMember m = new ProjectMember();
        m.setProject(project);
        m.setUserId(userId);
        m.setRole(role);
        m.setJoinedAt(joinedAt == null ? today : joinedAt);
        memberRepo.saveAndFlush(m);

        recorder.record(projectId, "MEMBER_CHANGED",
            user.getDisplayName() + " 참여 (" + roleLabel(role) + ")",
            null, state(m), blankToNull(reason), "MEMBER", m.getMemberId());
        notificationService.send(List.of(userId), projectId, "MEMBER_ADDED",
            "'" + project.getName() + "' 사업에 " + roleLabel(role) + "(으)로 추가되었습니다."
                + (m.getJoinedAt().isAfter(today) ? " 투입일 " + m.getJoinedAt() : ""));
        return toResponse(m, user, today);
    }

    public MemberResponse update(Long projectId, Long memberId, String role, LocalDate leftAt, String reason) {
        accessChecker.checkManage(projectId);
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("참여자 변경에는 사유가 필요합니다.");
        }
        ProjectMember m = memberRepo.findById(memberId)
            .filter(x -> x.getProject().getProjectId().equals(projectId))
            .orElseThrow(() -> new NoSuchElementException("Member not found: " + memberId));
        LocalDate today = LocalDate.now(clock);
        String newRole = role == null ? m.getRole() : role;
        LocalDate newLeftAt = leftAt == null ? m.getLeftAt() : leftAt;
        if (newLeftAt != null && newLeftAt.isBefore(m.getJoinedAt())) {
            throw new IllegalArgumentException("이탈일은 투입일보다 앞설 수 없습니다.");
        }
        if (newRole.equals(m.getRole()) && Objects.equals(newLeftAt, m.getLeftAt())) {
            return toResponse(m, userRepo.findById(m.getUserId()).orElse(null), today);
        }

        // 마지막 활성 PM 보호 (S1-4): PM 역할을 잃거나, 오늘 이전으로 끝나게 되면 다른 활성 PM이 있어야 한다
        boolean activePmNow = "PM".equals(m.getRole()) && isActive(m, today);
        boolean stillActivePm = "PM".equals(newRole) && (newLeftAt == null || newLeftAt.isAfter(today));
        if (activePmNow && !stillActivePm) {
            long otherPms = memberRepo.findActiveByProjectAndRole(projectId, "PM", today).stream()
                .filter(x -> !x.getMemberId().equals(memberId)).count();
            if (otherPms == 0) {
                throw new IllegalArgumentException("사업에 PM이 한 명뿐입니다. 새 PM을 먼저 지정하세요.");
            }
        }

        Map<String, Object> before = state(m);
        String oldRole = m.getRole();
        m.setRole(newRole);
        m.setLeftAt(newLeftAt);
        memberRepo.saveAndFlush(m);

        AppUser user = userRepo.findById(m.getUserId()).orElse(null);
        String name = user == null ? "사용자 " + m.getUserId() : user.getDisplayName();
        String summary = !oldRole.equals(newRole)
            ? name + " 역할: " + roleLabel(oldRole) + " → " + roleLabel(newRole)
            : name + " 참여 종료 예정일: " + (newLeftAt == null ? "없음" : newLeftAt);
        recorder.record(projectId, "MEMBER_CHANGED", summary, before, state(m), reason.strip(), "MEMBER", memberId);
        return toResponse(m, user, today);
    }

    /** 사용자 검색: 활성 PM 또는 PMO만 (S1-2). 재직 중인 사용자만, 최소 항목만 */
    @Transactional(readOnly = true)
    public List<UserSummary> searchUsers(String q) {
        accessChecker.checkCanSearchUsers();
        String query = q == null ? "" : q.strip().toLowerCase(Locale.ROOT);
        if (query.length() < 1) {
            return List.of();
        }
        List<AppUser> users = userRepo.search(query).stream()
            .filter(u -> "ACTIVE".equals(u.getEmploymentStatus()))
            .limit(SEARCH_LIMIT)
            .toList();
        var affs = affiliationLookup.ofUsers(users.stream().map(AppUser::getUserId).toList());
        return users.stream()
            .map(u -> new UserSummary(u.getUserId(), u.getUsername(), u.getDisplayName(), u.getDept(), u.getRankName(),
                affs.getOrDefault(u.getUserId(), List.of())))
            .toList();
    }

    // -------------------------------------------------------------------------

    private Map<Long, AppUser> usersOf(List<ProjectMember> members) {
        Map<Long, AppUser> map = new HashMap<>();
        userRepo.findAllById(members.stream().map(ProjectMember::getUserId).distinct().toList())
            .forEach(u -> map.put(u.getUserId(), u));
        return map;
    }

    private static boolean isActive(ProjectMember m, LocalDate today) {
        boolean joined = m.getJoinedAt() == null || !m.getJoinedAt().isAfter(today);
        return joined && (m.getLeftAt() == null || m.getLeftAt().isAfter(today));
    }

    private MemberResponse toResponse(ProjectMember m, AppUser u, LocalDate today) {
        return toResponse(m, u, today, affiliationLookup.of(m.getUserId()));
    }

    private static MemberResponse toResponse(ProjectMember m, AppUser u, LocalDate today,
                                             List<AffiliationResponse> affs) {
        return new MemberResponse(m.getMemberId(), m.getUserId(),
            u == null ? null : u.getUsername(), u == null ? null : u.getDisplayName(),
            u == null ? null : u.getDept(), u == null ? null : u.getEmploymentStatus(),
            m.getRole(), m.getJoinedAt(), m.getLeftAt(), isActive(m, today), affs);
    }

    private static Map<String, Object> state(ProjectMember m) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("userId", m.getUserId());
        s.put("role", m.getRole());
        s.put("joinedAt", m.getJoinedAt() == null ? null : m.getJoinedAt().toString());
        s.put("leftAt", m.getLeftAt() == null ? null : m.getLeftAt().toString());
        return s;
    }

    private static int roleOrder(String role) {
        return switch (role) {
            case "PM" -> 0;
            case "MEMBER" -> 1;
            case "APPROVER" -> 2;
            default -> 3;
        };
    }

    static String roleLabel(String role) {
        return switch (role) {
            case "PM" -> "PM";
            case "MEMBER" -> "참여자";
            case "APPROVER" -> "승인권자";
            case "EXTERNAL" -> "외부";
            default -> role;
        };
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
