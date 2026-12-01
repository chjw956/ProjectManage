package com.example.projtrack.auth.policy;

import java.util.Set;

/**
 * 권한 판정용 사업 정보.
 *
 * @param type          INTERNAL, GOV
 * @param securityLevel NORMAL(일반), CONFIDENTIAL(대외비), SECRET(기밀)
 * @param activeRoles   판정 대상 사용자의 이 사업 활성 참여 역할 (PM, MEMBER, APPROVER, EXTERNAL)
 * @param grantActive   판정 대상 사용자에게 이 사업의 유효한 기밀 열람 권한이 있는지
 */
public record ProjectAccessInfo(
    Long projectId,
    String type,
    String securityLevel,
    String ownerDeptCode,
    Set<String> activeRoles,
    boolean grantActive
) {
    public ProjectAccessInfo {
        activeRoles = activeRoles == null ? Set.of() : Set.copyOf(activeRoles);
    }

    /** 열람 권한 없음 */
    public ProjectAccessInfo(Long projectId, String type, String securityLevel, String ownerDeptCode,
                             Set<String> activeRoles) {
        this(projectId, type, securityLevel, ownerDeptCode, activeRoles, false);
    }

    public boolean secret() {
        return "SECRET".equals(securityLevel);
    }

    public boolean gov() {
        return "GOV".equals(type);
    }
}
