package com.example.projtrack.auth;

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

    /** 사업 조회 권한 (범위 FULL 또는 FULL_READ). 기밀 사업 비참여자는 거부. */
    public void checkRead(Long projectId) {
        Evaluation e = evaluate(projectId);
        if (!AccessPolicy.canRead(e.user(), e.info())) {
            throw denied(projectId);
        }
    }

    /** 사업 쓰기 권한 (활성 PM 또는 MEMBER). */
    public void checkWrite(Long projectId) {
        Evaluation e = evaluate(projectId);
        if (!AccessPolicy.canWrite(e.user(), e.info())) {
            throw denied(projectId);
        }
    }

    /** 사업 관리 권한 (활성 PM): 참여자 관리, 결정 확정, 사업 정보 수정. */
    public void checkManage(Long projectId) {
        Evaluation e = evaluate(projectId);
        if (!AccessPolicy.canManage(e.user(), e.info())) {
            throw denied(projectId);
        }
    }

    /** 예산 금액 조회 가능 여부 (PM·APPROVER·FINANCE·정부사업 GOV_MANAGER). false면 집행률만 반환한다. */
    public boolean canViewBudgetAmount(Long projectId) {
        Evaluation e = evaluate(projectId);
        return AccessPolicy.canViewBudgetAmount(e.user(), e.info());
    }

    /** 시스템 관리자 전용 기능. */
    public void checkAdmin() {
        UserContext user = requireActiveUser();
        if (!user.hasRole("ADMIN")) {
            throw new AccessDeniedException("관리자 권한이 필요합니다.");
        }
    }

    /** 재직 중인 등록 사용자만 통과. */
    public UserContext requireActiveUser() {
        return currentUser.current()
            .filter(UserContext::active)
            .orElseThrow(() -> new AccessDeniedException("사용 권한이 없는 계정입니다."));
    }

    /**
     * 목록용 일괄 판정. 사용자 참여 이력을 한 번만 조회한다(사업 수에 비례한 쿼리 없음).
     * 반환 맵의 순서는 입력 순서와 같다.
     */
    public Map<Long, ProjectScope> scopeOf(Collection<Project> projects) {
        UserContext user = currentUser.current().orElse(null);
        LocalDate today = LocalDate.now(clock);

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
            result.put(p.getProjectId(), AccessPolicy.scope(user, info(p, roles)));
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
        return new Evaluation(user, info(project, roles));
    }

    private static ProjectAccessInfo info(Project p, java.util.Set<String> roles) {
        return new ProjectAccessInfo(p.getProjectId(), p.getType(), p.getSecurityLevel(),
            p.getOwnerDeptCode(), roles);
    }

    private static MemberPeriod period(ProjectMember m) {
        return new MemberPeriod(m.getRole(), m.getJoinedAt(), m.getLeftAt());
    }

    private static AccessDeniedException denied(Long projectId) {
        return new AccessDeniedException("사업 접근 권한이 없습니다: " + projectId);
    }
}
