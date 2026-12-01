package com.example.projtrack.auth.policy;

import java.util.Set;

/**
 * 권한 판정용 사용자 정보. 동기화된 로컬 app_user에서 만든다 (요청 중 e-HR 호출 없음).
 *
 * @param employmentStatus ACTIVE, LEAVE, RETIRED
 * @param globalRoles      ADMIN, FINANCE, GOV_MANAGER
 */
public record UserContext(
    Long userId,
    String username,
    String employmentStatus,
    String deptCode,
    boolean deptHead,
    Set<String> globalRoles
) {
    public UserContext {
        globalRoles = globalRoles == null ? Set.of() : Set.copyOf(globalRoles);
    }

    public boolean active() {
        return "ACTIVE".equals(employmentStatus);
    }

    public boolean hasRole(String role) {
        return globalRoles.contains(role);
    }
}
