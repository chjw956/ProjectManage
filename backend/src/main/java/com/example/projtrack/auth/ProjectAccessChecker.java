package com.example.projtrack.auth;

import com.example.projtrack.auth.audit.AuditRecorder;
import com.example.projtrack.auth.grant.ProjectAccessGrantRepository;
import com.example.projtrack.auth.policy.AccessPolicy;
import com.example.projtrack.auth.policy.MemberPeriod;
import com.example.projtrack.auth.policy.ProjectAccessInfo;
import com.example.projtrack.auth.policy.ProjectScope;
import com.example.projtrack.auth.policy.UserContext;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.domain.ProjectMember;
import com.example.projtrack.project.repository.ProjectMemberRepository;
import com.example.projtrack.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.stream.Collectors;

/**
 * 사업 단위 접근 권한 확인. 모든 서비스 메서드 시작 시 호출한다.
 * 판정 규칙은 {@link AccessPolicy}, 설계는 docs/plans/slice-auth-ehr.md §2.
 *
 * <ul>
 *   <li>존재하지 않는 사업 → {@link NoSuchElementException} (404)</li>
 *   <li>권한 없음 → {@link AccessDeniedException} (403)</li>
 *   <li>사용자 정보는 동기화된 로컬 app_user에서 읽는다 (e-HR 호출 없음)</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectAccessChecker {

    private final CurrentUserProvider currentUser;
    private final ProjectRepository projectRepo;
    private final ProjectMemberRepository memberRepo;
    private final Clock clock;
    private final ProjectAccessGrantRepository grantRepo;
    private final AuditRecorder auditRecorder;

    /** 사업 조회 권한 (범위 FULL 또는 FULL_READ). 기밀 사업 비참여자는 거부. PMO·열람 권한 조회는 감사 기록. */
    public void checkRead(Long projectId) {
        Evaluation e = evaluate(projectId);
        if (!AccessPolicy.canRead(e.user(), e.info())) {
            throw denied(e, projectId);
        }
        audit(e, projectId, "READ");
    }

    /**
     * 파일 내려받기: 조회 권한 + 감사 로그 DOWNLOAD (logging-review.md L-F, 결정 L-6).
     * 비참여자(PMO·열람 권한)와 기밀 사업은 매번 남긴다. 그 외 참여자·소관 팀장 일반 사업은 남기지 않는다.
     */
    public void checkDownload(Long projectId, String fileName) {
        Evaluation e = evaluate(projectId);
        if (!AccessPolicy.canRead(e.user(), e.info())) {
            throw denied(e, projectId);
        }
        var basis = AccessPolicy.decide(e.user(), e.info()).basis();
        if (basis.audited() || "SECRET".equals(e.info().securityLevel())) {
            auditRecorder.download(e.user(), projectId, basis, fileName);
        }
    }

    /** 사업 쓰기 권한 (활성 PM 또는 MEMBER). PMO는 참여자로 들어가야 쓸 수 있다. */
    public void checkWrite(Long projectId) {
        Evaluation e = evaluate(projectId);
        if (!AccessPolicy.canWrite(e.user(), e.info())) {
            throw denied(e, projectId);
        }
        audit(e, projectId, "WRITE");
    }

    /** 사업 관리 권한 (활성 PM, 또는 PMO(기밀 제외)): 참여자·PM 지정, 사업 정보, 보관. PMO는 감사 기록. */
    public void checkManage(Long projectId) {
        Evaluation e = evaluate(projectId);
        if (!AccessPolicy.canManage(e.user(), e.info())) {
            throw denied(e, projectId);
        }
        audit(e, projectId, "MANAGE");
    }

    /** 활성 PM만 (결정 확정, 기밀 열람 승인). PMO 제외. */
    public UserContext checkActivePm(Long projectId) {
        Evaluation e = evaluate(projectId);
        if (!AccessPolicy.canConfirmDecision(e.user(), e.info())) {
            throw denied(e, projectId);
        }
        return e.user();
    }

    /** 지금 사용자가 활성 PM인지 (화면 버튼 표시용, 거부·감사 기록 없음) */
    public boolean isActivePm(Long projectId) {
        Evaluation e = evaluate(projectId);
        return AccessPolicy.canConfirmDecision(e.user(), e.info());
    }

    /** 보관(종료): 활성 PM 또는 PMO(기밀 제외). PMO는 감사 기록 (slice-admin.md A-2) */
    public UserContext checkArchive(Long projectId) {
        Evaluation e = evaluate(projectId);
        if (!AccessPolicy.canArchive(e.user(), e.info())) {
            boolean alreadyArchived = e.info().archived() && e.user() != null
                && AccessPolicy.canRead(e.user(), e.info());
            throw alreadyArchived ? new IllegalArgumentException("이미 보관된 사업입니다.") : denied(e, projectId);
        }
        audit(e, projectId, "MANAGE");
        return e.user();
    }

    /** 보관 해제: PMO만 (기밀 사업 포함). 참여자가 아니면 감사 기록 */
    public UserContext checkUnarchive(Long projectId) {
        Evaluation e = evaluate(projectId);
        if (e.user() == null || !e.user().active() || !e.user().hasRole(AccessPolicy.PMO)) {
            throw denied(e, projectId);
        }
        if (!AccessPolicy.canUnarchive(e.user(), e.info())) {
            throw new IllegalArgumentException("보관된 사업이 아닙니다.");
        }
        if (e.info().activeRoles().isEmpty()) {
            auditRecorder.access(e.user(), projectId, "MANAGE", com.example.projtrack.auth.policy.AccessBasis.PMO);
        }
        return e.user();
    }

    /** 지금 사용자가 보관 해제할 수 있는지 (화면 버튼 표시용) */
    public boolean canUnarchive(Long projectId) {
        Evaluation e = evaluate(projectId);
        return e.user() != null && AccessPolicy.canUnarchive(e.user(), e.info());
    }

    /** 보관된 사업이면 거부 (조회 권한만으로 하는 쓰기 — 댓글 등) */
    public void requireNotArchived(Long projectId) {
        Project p = projectRepo.findById(projectId)
            .orElseThrow(() -> new NoSuchElementException("Project not found: " + projectId));
        if (p.getArchivedAt() != null) {
            throw new AccessDeniedException("보관(종료)된 사업은 읽기 전용입니다: " + projectId);
        }
    }

    /** 지금 사용자가 쓰기 권한(활성 PM·MEMBER)이 있는지 (화면 버튼 표시용, 거부·감사 기록 없음) */
    public boolean canWrite(Long projectId) {
        Evaluation e = evaluate(projectId);
        return AccessPolicy.canWrite(e.user(), e.info());
    }

    /** 지금 사용자가 사업 관리 권한(활성 PM, PMO(기밀 제외))이 있는지 (화면 버튼 표시용, 거부·감사 기록 없음) */
    public boolean canManage(Long projectId) {
        Evaluation e = evaluate(projectId);
        return AccessPolicy.canManage(e.user(), e.info());
    }

    /**
     * 다른 사용자가 이 사업을 조회할 수 있는지 (멘션·알림 수신 대상 판정용, 감사 기록 없음).
     */
    public boolean canRead(UserContext other, Long projectId) {
        if (other == null) return false;
        Project project = projectRepo.findById(projectId)
            .orElseThrow(() -> new NoSuchElementException("Project not found: " + projectId));
        var periods = memberRepo.findByProjectProjectIdAndUserId(projectId, other.userId()).stream()
            .map(ProjectAccessChecker::period).toList();
        var roles = AccessPolicy.activeRoles(periods, LocalDate.now(clock));
        boolean grant = "SECRET".equals(project.getSecurityLevel()) && other.hasRole(AccessPolicy.PMO)
            && grantRepo.existsActive(projectId, other.userId(), java.time.OffsetDateTime.now(clock));
        return AccessPolicy.canRead(other, info(project, roles, grant));
    }

    /** 사업 존재 확인 + 판정 결과 (권한 검사 없이 범위만 알아야 할 때, 예: 열람 요청 가능 여부) */
    public AccessPolicy.Decision decisionOf(Long projectId) {
        Evaluation e = evaluate(projectId);
        return AccessPolicy.decide(e.user(), e.info());
    }

    /** 재직 중인 PMO만 */
    public UserContext requirePmo() {
        UserContext user = requireActiveUser();
        if (!user.hasRole(AccessPolicy.PMO)) {
            throw deniedGlobal(user, "PMO", "PMO 권한이 필요합니다.");
        }
        return user;
    }

    /** 사용자 검색: 활성 PM이거나 PMO (S1-2) */
    public UserContext checkCanSearchUsers() {
        UserContext user = requireActiveUser();
        boolean pmSomewhere = !memberRepo.findActiveByUserId(user.userId(), LocalDate.now(clock)).stream()
            .filter(m -> "PM".equals(m.getRole())).toList().isEmpty();
        if (!pmSomewhere && !user.hasRole(AccessPolicy.PMO)) {
            throw deniedGlobal(user, "PM_OR_PMO", "사용자 검색은 사업 PM 또는 PMO만 할 수 있습니다.");
        }
        return user;
    }

    /** 예산 금액 조회 가능 여부 (PM·APPROVER·FINANCE·PMO, 기밀은 열람 권한이 있을 때만). false면 집행률만 반환한다. */
    public boolean canViewBudgetAmount(Long projectId) {
        Evaluation e = evaluate(projectId);
        return AccessPolicy.canViewBudgetAmount(e.user(), e.info());
    }

    /** 시스템 관리자 전용 기능 (사용자·역할·e-HR 동기화). */
    public UserContext checkAdmin() {
        UserContext user = requireActiveUser();
        if (!user.hasRole(AccessPolicy.SYS_ADMIN)) {
            throw deniedGlobal(user, "SYS_ADMIN", "시스템 관리자 권한이 필요합니다.");
        }
        return user;
    }

    /** 재직 중인 등록 사용자만 통과. */
    public UserContext requireActiveUser() {
        var user = currentUser.current();
        if (user.isPresent() && user.get().active()) return user.get();
        // 미등록·휴직·퇴사 계정의 사용 시도
        auditRecorder.denied(user.map(UserContext::userId).orElse(null),
            currentUser.currentUsername().orElse(null), null, "ACTIVE_USER");
        throw new AccessDeniedException("사용 권한이 없는 계정입니다.");
    }

    /**
     * 목록용 일괄 판정. 사용자 참여 이력을 한 번만 조회한다(사업 수에 비례한 쿼리 없음).
     * 반환 맵의 순서는 입력 순서와 같다.
     */
    public Map<Long, ProjectScope> scopeOf(Collection<Project> projects) {
        UserContext user = currentUser.current().orElse(null);
        LocalDate today = LocalDate.now(clock);

        // PMO의 기밀 사업 열람 권한 (기밀 사업이 있을 때만 조회)
        java.util.Set<Long> granted = java.util.Set.of();
        if (user != null && user.hasRole(AccessPolicy.PMO)) {
            var secretIds = projects.stream().filter(p -> "SECRET".equals(p.getSecurityLevel()))
                .map(Project::getProjectId).toList();
            if (!secretIds.isEmpty()) {
                granted = java.util.Set.copyOf(
                    grantRepo.findActiveProjectIds(user.userId(), secretIds, java.time.OffsetDateTime.now(clock)));
            }
        }

        Map<Long, List<MemberPeriod>> periodsByProject = user == null
            ? Map.of()
            : memberRepo.findByUserIdWithProject(user.userId()).stream()
                .collect(Collectors.groupingBy(
                    m -> m.getProject().getProjectId(),
                    Collectors.mapping(ProjectAccessChecker::period, Collectors.toList())));

        Map<Long, ProjectScope> result = new LinkedHashMap<>();
        for (Project p : projects) {
            var roles = AccessPolicy.activeRoles(
                periodsByProject.getOrDefault(p.getProjectId(), List.of()), today);
            result.put(p.getProjectId(), AccessPolicy.scope(user, info(p, roles, granted.contains(p.getProjectId()))));
        }
        return result;
    }

    // -------------------------------------------------------------------------

    private record Evaluation(UserContext user, ProjectAccessInfo info) {}

    private Evaluation evaluate(Long projectId) {
        Project project = projectRepo.findById(projectId)
            .orElseThrow(() -> new NoSuchElementException("Project not found: " + projectId));
        UserContext user = currentUser.current().orElse(null);
        if (user == null) {
            return new Evaluation(null, info(project, java.util.Set.of()));
        }
        var periods = memberRepo.findByProjectProjectIdAndUserId(projectId, user.userId()).stream()
            .map(ProjectAccessChecker::period)
            .toList();
        var roles = AccessPolicy.activeRoles(periods, LocalDate.now(clock));
        // 열람 권한은 PMO가 기밀 사업에 접근할 때만 의미가 있으므로 그때만 조회한다
        boolean grant = "SECRET".equals(project.getSecurityLevel()) && user.hasRole(AccessPolicy.PMO)
            && grantRepo.existsActive(projectId, user.userId(), java.time.OffsetDateTime.now(clock));
        return new Evaluation(user, info(project, roles, grant));
    }

    private static ProjectAccessInfo info(Project p, java.util.Set<String> roles) {
        return info(p, roles, false);
    }

    private static ProjectAccessInfo info(Project p, java.util.Set<String> roles, boolean grantActive) {
        return new ProjectAccessInfo(p.getProjectId(), p.getType(), p.getSecurityLevel(),
            p.getOwnerDeptCode(), roles, grantActive, p.getArchivedAt() != null);
    }

    /** 참여자가 아닌 관리 목적 접근(PMO·열람 권한)은 감사 로그에 남긴다 */
    private void audit(Evaluation e, Long projectId, String action) {
        var basis = AccessPolicy.decide(e.user(), e.info()).basis();
        if (basis.audited()) {
            auditRecorder.access(e.user(), projectId, action, basis);
        }
    }

    private static MemberPeriod period(ProjectMember m) {
        return new MemberPeriod(m.getRole(), m.getJoinedAt(), m.getLeftAt());
    }

    /** 사업 권한 거부: 감사 로그 DENIED(10분 1건)를 남기고 예외를 돌려준다 */
    private AccessDeniedException denied(Evaluation e, Long projectId) {
        // 볼 수 있는 보관 사업에 쓰려는 것은 권한 침범이 아니라 읽기 전용 규칙이다 (기록하지 않는다)
        if (e.user() != null && e.info().archived() && AccessPolicy.canRead(e.user(), e.info())) {
            return new AccessDeniedException("보관(종료)된 사업은 읽기 전용입니다: " + projectId);
        }
        auditRecorder.denied(e.user() == null ? null : e.user().userId(),
            e.user() == null ? currentUser.currentUsername().orElse(null) : e.user().username(), projectId, "PROJECT");
        return new AccessDeniedException("사업 접근 권한이 없습니다: " + projectId);
    }

    /** 전역 권한(PMO·SYS_ADMIN 등) 거부: 감사 로그 DENIED(사업 없음, 10분 1건) */
    private AccessDeniedException deniedGlobal(UserContext user, String required, String message) {
        auditRecorder.denied(user.userId(), user.username(), null, required);
        return new AccessDeniedException(message);
    }
}
