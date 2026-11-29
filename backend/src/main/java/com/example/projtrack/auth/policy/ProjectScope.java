package com.example.projtrack.auth.policy;

/**
 * 사용자가 한 사업에 대해 갖는 조회 범위.
 *
 * <ul>
 *   <li>{@link #FULL}: 활성 참여자. 역할에 따라 쓰기 가능</li>
 *   <li>{@link #FULL_READ}: 팀장·정부사업 관리자·관리자. 조회만</li>
 *   <li>{@link #MASKED}: 기밀 사업을 볼 범위는 있지만 참여자가 아님. 목록에 이름·상태만</li>
 *   <li>{@link #NONE}: 목록에도 나오지 않고, 상세 조회는 403</li>
 * </ul>
 */
public enum ProjectScope {
    NONE, MASKED, FULL_READ, FULL;

    public boolean canRead() {
        return this == FULL || this == FULL_READ;
    }

    public boolean visibleInList() {
        return this != NONE;
    }
}
