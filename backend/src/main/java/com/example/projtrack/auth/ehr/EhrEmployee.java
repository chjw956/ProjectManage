package com.example.projtrack.auth.ehr;

/**
 * e-HR 사원 1명 (전체 스냅샷의 한 행).
 *
 * @param empNo        사번 (매칭 키)
 * @param loginId      AD 로그인 계정. 사번 매칭이 안 되면 app_user.username과 맞춰 본다 (§9 Q2). 없으면 null
 * @param email        없으면 null
 * @param positionCode 직책 코드 (§9 Q6, Q11)
 * @param deptHead     팀장 여부
 * @param statusCode   e-HR 재직상태 원본 코드 (스테이징·오류 메시지용)
 * @param status       매핑된 재직상태. 매핑에 없는 코드면 null → 동기화가 회차를 중단한다 (결정 E-6)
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
    String statusCode,
    EmploymentStatus status
) {

    /** 원본 코드가 따로 없는 구현(가짜 e-HR 등): 원본 코드 = 상태 이름 */
    public EhrEmployee(String empNo, String loginId, String name, String email, String deptCode, String deptName,
                       String rankName, String positionCode, boolean deptHead, EmploymentStatus status) {
        this(empNo, loginId, name, email, deptCode, deptName, rankName, positionCode, deptHead,
            status == null ? null : status.name(), status);
    }
}
