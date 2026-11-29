package com.example.projtrack.auth.policy;

import java.util.Set;

/**
 * 권한 판정용 사업 정보.
 *
 * @param type          INTERNAL, GOV
 * @param securityLevel NORMAL(일반), CONFIDENTIAL(대외비), SECRET(기밀)
 * @param activeRoles   판정 대상 사용자의 이 사업 활성 참여 역할 (PM, MEMBER, APPROVER, EXTERNAL)
 */
public record ProjectAccessInfo(
    Long projectId,
    String type,
    String securityLevel,
    String ownerDeptCode,
    Set<String> activeRoles
) {
    public ProjectAccessInfo {
        activeRoles = activeRoles == null ? Set.of() : Set.copyOf(activeRoles);
    }

    public boolean secret() {
        return "SECRET".equals(securityLevel);
    }

    public boolean gov() {
        return "GOV".equals(type);
    }
}
