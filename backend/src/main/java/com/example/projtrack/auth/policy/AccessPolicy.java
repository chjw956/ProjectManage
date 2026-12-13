package com.example.projtrack.auth.policy;

import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 사업 단위 권한 판정 규칙 (순수 함수, DB·Spring 의존 없음).
 * 설계: docs/plans/slice-auth-ehr.md §2, 관리자 역할: docs/plans/slice-collab-base.md §A (결정 D-1~D-9)
 *
 * <ul>
 *   <li>SYS_ADMIN은 사업 내용을 보지 않는다 (모든 사업 NONE)</li>
 *   <li>PMO는 일반·대외비 사업을 조회·관리한다(쓰기 없음). 기밀 사업은 이름·상태만, 유효한 열람 권한이 있으면 조회만</li>
 *   <li>대외비(CONFIDENTIAL)는 지금 일반(NORMAL)과 같은 규칙이다. 추후 기준이 정해지면 분리한다</li>
 * </ul>
 */
public final class AccessPolicy {

    public static final String PMO = "PMO";
    public static final String SYS_ADMIN = "SYS_ADMIN";
    public static final String FINANCE = "FINANCE";

    private static final Set<String> WRITE_ROLES = Set.of("PM", "MEMBER");
    private static final Set<String> BUDGET_ROLES = Set.of("PM", "APPROVER");

    /** 조회 범위와 그 근거 */
    public record Decision(ProjectScope scope, AccessBasis basis) {
        static final Decision NONE = new Decision(ProjectScope.NONE, AccessBasis.NONE);
    }

    private AccessPolicy() {}

    /** 활성 참여 역할: 투입일이 지났고(당일 포함) left_at이 없거나 오늘보다 뒤인 행. */
    public static Set<String> activeRoles(Collection<MemberPeriod> memberships, LocalDate today) {
        Set<String> roles = new LinkedHashSet<>();
        for (MemberPeriod m : memberships) {
            if (m.activeOn(today)) {
                roles.add(m.role());
            }
        }
        return roles;
    }

    public static Decision decide(UserContext user, ProjectAccessInfo project) {
        if (user == null || !user.active()) {
            return Decision.NONE;
        }
        if (!project.activeRoles().isEmpty()) {
            return new Decision(ProjectScope.FULL, AccessBasis.MEMBER);
        }
        boolean deptHeadOfOwner = user.deptHead()
            && project.ownerDeptCode() != null
            && project.ownerDeptCode().equals(user.deptCode());
        boolean pmo = user.hasRole(PMO);

        if (project.secret()) {
            if (pmo && project.grantActive()) {
                return new Decision(ProjectScope.FULL_READ, AccessBasis.GRANT);
            }
            if (deptHeadOfOwner) return new Decision(ProjectScope.MASKED, AccessBasis.DEPT_HEAD);
            if (pmo) return new Decision(ProjectScope.MASKED, AccessBasis.PMO);
            return Decision.NONE;
        }
        // 소관 팀장 접근은 평소 업무라 감사 대상이 아니므로 PMO보다 먼저 판정한다
        if (deptHeadOfOwner) return new Decision(ProjectScope.FULL_READ, AccessBasis.DEPT_HEAD);
        if (pmo) return new Decision(ProjectScope.FULL_READ, AccessBasis.PMO);
        return Decision.NONE;
    }

    public static ProjectScope scope(UserContext user, ProjectAccessInfo project) {
        return decide(user, project).scope();
    }

    public static boolean canRead(UserContext user, ProjectAccessInfo project) {
        return scope(user, project).canRead();
    }

    /** 업무 내용 쓰기: 활성 PM·MEMBER만 (PMO는 참여자로 들어가야 한다, D-2). 보관 사업은 아무도 못 쓴다 */
    public static boolean canWrite(UserContext user, ProjectAccessInfo project) {
        return !project.archived() && scope(user, project) == ProjectScope.FULL
            && project.activeRoles().stream().anyMatch(WRITE_ROLES::contains);
    }

    /** 관리(참여자·PM 지정, 사업 정보, 보관): 활성 PM, 또는 PMO(기밀 사업 제외) */
    public static boolean canManage(UserContext user, ProjectAccessInfo project) {
        if (project.archived() || !canRead(user, project)) {
            return false;
        }
        return project.activeRoles().contains("PM") || (user.hasRole(PMO) && !project.secret());
    }

    /** 결정 확정: 활성 PM만 (PMO 제외) */
    public static boolean canConfirmDecision(UserContext user, ProjectAccessInfo project) {
        return !project.archived() && scope(user, project) == ProjectScope.FULL && project.activeRoles().contains("PM");
    }

    /** 보관(종료): 관리 권한과 같다 — 활성 PM, 또는 PMO(기밀 제외). 이미 보관된 사업은 false */
    public static boolean canArchive(UserContext user, ProjectAccessInfo project) {
        return canManage(user, project);
    }

    /** 보관 해제: 재직 중인 PMO만 (기밀 사업도 — 내용을 보지 않고 상태만 되돌린다). 보관된 사업만 */
    public static boolean canUnarchive(UserContext user, ProjectAccessInfo project) {
        return project.archived() && user.active() && user.hasRole(PMO);
    }

    /** 예산 금액 조회: 조회 가능 + (PM·APPROVER 참여 | FINANCE | PMO). 기밀의 PMO는 열람 권한으로 조회 가능할 때만. */
    public static boolean canViewBudgetAmount(UserContext user, ProjectAccessInfo project) {
        if (!canRead(user, project)) {
            return false;
        }
        return project.activeRoles().stream().anyMatch(BUDGET_ROLES::contains)
            || user.hasRole(FINANCE)
            || user.hasRole(PMO);
    }
}
