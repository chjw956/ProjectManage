package com.example.projtrack.auth.policy;

import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 사업 단위 권한 판정 규칙 (순수 함수, DB·Spring 의존 없음).
 * 설계: docs/plans/slice-auth-ehr.md §2
 *
 * <p>대외비(CONFIDENTIAL)는 지금 일반(NORMAL)과 같은 규칙이다. 추후 기준이 정해지면 분리한다.</p>
 */
public final class AccessPolicy {

    private static final Set<String> WRITE_ROLES = Set.of("PM", "MEMBER");
    private static final Set<String> BUDGET_ROLES = Set.of("PM", "APPROVER");

    private AccessPolicy() {}

    /** 활성 참여 역할: left_at이 없거나 오늘보다 뒤인 행. */
    public static Set<String> activeRoles(Collection<MemberPeriod> memberships, LocalDate today) {
        Set<String> roles = new LinkedHashSet<>();
        for (MemberPeriod m : memberships) {
            if (m.leftAt() == null || m.leftAt().isAfter(today)) {
                roles.add(m.role());
            }
        }
        return roles;
    }

    public static ProjectScope scope(UserContext user, ProjectAccessInfo project) {
        if (user == null || !user.active()) {
            return ProjectScope.NONE;
        }
        if (!project.activeRoles().isEmpty()) {
            return ProjectScope.FULL;
        }
        if (hasOversight(user, project)) {
            return project.secret() ? ProjectScope.MASKED : ProjectScope.FULL_READ;
        }
        return ProjectScope.NONE;
    }

    public static boolean canRead(UserContext user, ProjectAccessInfo project) {
        return scope(user, project).canRead();
    }

    public static boolean canWrite(UserContext user, ProjectAccessInfo project) {
        return scope(user, project) == ProjectScope.FULL
            && project.activeRoles().stream().anyMatch(WRITE_ROLES::contains);
    }

    public static boolean canManage(UserContext user, ProjectAccessInfo project) {
        return scope(user, project) == ProjectScope.FULL
            && project.activeRoles().contains("PM");
    }

    /** 예산 금액 조회: 조회 가능 + (PM·APPROVER 참여 | FINANCE | 정부사업의 GOV_MANAGER). */
    public static boolean canViewBudgetAmount(UserContext user, ProjectAccessInfo project) {
        if (!canRead(user, project)) {
            return false;
        }
        return project.activeRoles().stream().anyMatch(BUDGET_ROLES::contains)
            || user.hasRole("FINANCE")
            || (project.gov() && user.hasRole("GOV_MANAGER"));
    }

    /** 참여하지 않아도 조회 범위가 생기는 경우: 소관 팀장, 정부사업 관리자(정부사업), 시스템 관리자. */
    private static boolean hasOversight(UserContext user, ProjectAccessInfo project) {
        boolean deptHeadOfOwner = user.deptHead()
            && project.ownerDeptCode() != null
            && project.ownerDeptCode().equals(user.deptCode());
        boolean govManager = project.gov() && user.hasRole("GOV_MANAGER");
        return deptHeadOfOwner || govManager || user.hasRole("ADMIN");
    }
}
