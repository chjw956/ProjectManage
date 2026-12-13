package com.example.projtrack.auth.policy;

import java.util.Set;

/**
 * 권한 판정용 사업 정보.
 *
 * @param type          INTERNAL, GOV
 * @param securityLevel NORMAL(일반), CONFIDENTIAL(대외비), SECRET(기밀)
 * @param activeRoles   판정 대상 사용자의 이 사업 활성 참여 역할 (PM, MEMBER, APPROVER, EXTERNAL)
 * @param grantActive   판정 대상 사용자에게 이 사업의 유효한 기밀 열람 권한이 있는지
 * @param archived      보관(종료)된 사업이면 true → 읽기 전용 (slice-admin.md A-2)
 */
public record ProjectAccessInfo(
    Long projectId,
    String type,
    String securityLevel,
    String ownerDeptCode,
    Set<String> activeRoles,
    boolean grantActive,
    boolean archived
) {
    public ProjectAccessInfo {
        activeRoles = activeRoles == null ? Set.of() : Set.copyOf(activeRoles);
    }

    /** 보관되지 않은 사업 */
    public ProjectAccessInfo(Long projectId, String type, String securityLevel, String ownerDeptCode,
                             Set<String> activeRoles, boolean grantActive) {
        this(projectId, type, securityLevel, ownerDeptCode, activeRoles, grantActive, false);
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
