package com.example.projtrack.auth.policy;

import java.util.Set;

/**
 * 권한 판정용 사용자 정보. 동기화된 로컬 app_user에서 만든다 (요청 중 e-HR 호출 없음).
 *
 * @param employmentStatus ACTIVE, LEAVE, RETIRED
 * @param globalRoles      SYS_ADMIN, PMO, FINANCE
 * @param headOfDeptCodes  팀장으로 있는 부서 코드. 겸직이면 재직 중인 소속마다 (V21)
 */
public record UserContext(
    Long userId,
    String username,
    String employmentStatus,
    String deptCode,
    boolean deptHead,
    Set<String> globalRoles,
    Set<String> headOfDeptCodes
) {
    public UserContext {
        globalRoles = globalRoles == null ? Set.of() : Set.copyOf(globalRoles);
        headOfDeptCodes = headOfDeptCodes == null ? Set.of() : Set.copyOf(headOfDeptCodes);
    }

    /** 소속이 하나인 사용자: 팀장이면 대표 부서만 */
    public UserContext(Long userId, String username, String employmentStatus, String deptCode, boolean deptHead,
                       Set<String> globalRoles) {
        this(userId, username, employmentStatus, deptCode, deptHead, globalRoles,
            deptHead && deptCode != null ? Set.of(deptCode) : Set.of());
    }

    /** 이 부서의 팀장인지 (겸직 소속 포함) */
    public boolean headOf(String deptCode) {
        return deptCode != null && headOfDeptCodes.contains(deptCode);
    }

    public boolean active() {
        return "ACTIVE".equals(employmentStatus);
    }

    public boolean hasRole(String role) {
        return globalRoles.contains(role);
    }
}
