package com.example.projtrack.auth.policy;

/**
 * 사업 조회 권한의 근거. 참여자가 아닌 사람의 접근(PMO, 기밀 열람 권한)은 감사 로그에 남긴다.
 */
public enum AccessBasis {
    MEMBER, DEPT_HEAD, PMO, GRANT, NONE;

    /** 감사 로그 대상 근거 (참여자가 아닌 관리 목적 접근) */
    public boolean audited() {
        return this == PMO || this == GRANT;
    }
}
