package com.example.projtrack.wa.draft;

import java.util.Map;
import java.util.Set;

/**
 * 증적 기안 규칙 (slice-wa.md §F-1·§F-5, 결정 C-5·C-28·C-34). 순수 함수.
 */
public final class DraftRules {

    private DraftRules() {}

    public static final int MAX_TXNS = 50;

    /** 거래를 잠그는 기안 상태. 반려·취소는 잠금을 푼다 */
    public static final Set<String> LOCKING = Set.of("PENDING", "DRAFTED", "APPROVED");

    /** 허용하는 상태 이동 (C-28·C-29) */
    private static final Map<String, Set<String>> MOVES = Map.of(
        "PENDING", Set.of("DRAFTED", "CANCELED"),
        "DRAFTED", Set.of("APPROVED", "REJECTED"));

    /**
     * 이 거래를 기안에 넣을 수 없는 이유. 넣을 수 있으면 null.
     *
     * @param matchedHere  이 사업에 연결됨
     * @param waStatus     WA 결재 상태 (결재완료만)
     * @param gov          정부사업 (비목 필수)
     * @param budgetLineId 연결 비목
     * @param summary      적요 (필수)
     * @param subItem      세목 (필수, C-5)
     * @param draftId      이미 걸린 기안
     */
    public static String block(boolean matchedHere, String waStatus, boolean gov, Long budgetLineId, String summary,
                               String subItem, Long draftId) {
        if (draftId != null) return "이미 증적 기안에 들어간 거래입니다.";
        if (!matchedHere) return "이 사업에 연결된 거래만 기안할 수 있습니다.";
        if (!"APPROVED".equals(waStatus)) return "WA 결재완료된 거래만 기안할 수 있습니다.";
        if (gov && budgetLineId == null) return "비목을 연결하세요.";
        if (blank(summary)) return "적요를 입력하세요.";
        if (blank(subItem)) return "세목을 입력하세요.";
        return null;
    }

    public static boolean canMove(String from, String to) {
        return MOVES.getOrDefault(from, Set.of()).contains(to);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
