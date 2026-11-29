package com.example.projtrack.auth.ehr;

/**
 * e-HR 사원 1명 (전체 스냅샷의 한 행).
 *
 * @param empNo        사번 (매칭 키)
 * @param loginId      AD 로그인 계정. 사번 매칭이 안 되면 app_user.username과 맞춰 본다 (§9 Q2). 없으면 null
 * @param email        없으면 null
 * @param positionCode 직책 코드 (§9 Q6, Q11)
 * @param deptHead     팀장 여부
 */
public record EhrEmployee(
    String empNo,
    String loginId,
    String name,
    String email,
    String deptCode,
    String deptName,
    String rankName,
    String positionCode,
    boolean deptHead,
    EmploymentStatus status
) {}
