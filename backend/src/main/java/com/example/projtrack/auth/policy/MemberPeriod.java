package com.example.projtrack.auth.policy;

import java.time.LocalDate;

/**
 * project_member 한 행의 역할과 투입·이탈일.
 * 활성: 투입일이 오늘 이전(같은 날 포함)이고, 이탈일이 없거나 오늘보다 뒤.
 */
public record MemberPeriod(String role, LocalDate joinedAt, LocalDate leftAt) {

    /** 투입일 미지정(이미 투입된 것으로 봄) */
    public MemberPeriod(String role, LocalDate leftAt) {
        this(role, null, leftAt);
    }

    public boolean activeOn(LocalDate today) {
        boolean joined = joinedAt == null || !joinedAt.isAfter(today);
        boolean notLeft = leftAt == null || leftAt.isAfter(today);
        return joined && notLeft;
    }
}
