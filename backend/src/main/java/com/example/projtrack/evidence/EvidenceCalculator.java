package com.example.projtrack.evidence;

import java.time.LocalDate;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 증빙 누락 판정·집계 (slice-evidence.md §E, calc-rules §7). 순수 함수.
 *
 * <p>누락 = 상태가 미제출(MISSING)이고, 대상이 "증빙이 있어야 할 때"가 됨:</p>
 * <ul>
 *   <li>집행 항목: 실집행이 있음 (계획만 있으면 아직 증빙이 없는 게 정상)</li>
 *   <li>의무 일정: 완료 처리됨, 또는 기한이 지남 (기한 당일은 아님)</li>
 * </ul>
 */
public final class EvidenceCalculator {

    public static final List<String> STATUSES = List.of("MISSING", "SUBMITTED", "CONFIRMED", "NOT_APPLICABLE");

    private EvidenceCalculator() {}

    public static boolean missing(String status, String targetType, LocalDate paymentActualDate,
                                  LocalDate obligationDoneDate, LocalDate obligationDeadline, LocalDate today) {
        if (!"MISSING".equals(status)) return false;
        return switch (targetType) {
            case "PAYMENT" -> paymentActualDate != null;
            case "OBLIGATION" -> obligationDoneDate != null
                || (obligationDeadline != null && today.isAfter(obligationDeadline));
            default -> false;
        };
    }

    /** 집계 입력: 대상 유형, 집행 항목의 비목(없으면 null), 상태, 누락 여부 */
    public record Fact(String targetType, Long lineId, String status, boolean missing) {}

    /**
     * @param missingByLine 집행 항목의 비목별 누락 수. 미연결 집행은 키 null. 누락이 없는 비목은 키 없음
     */
    public record Summary(int total, int missing, int submitted, int confirmed, int notApplicable,
                          int obligationMissing, Map<Long, Integer> missingByLine) {}

    public static Summary summarize(List<Fact> facts) {
        int missing = 0, submitted = 0, confirmed = 0, na = 0, obligationMissing = 0;
        Map<Long, Integer> byLine = new HashMap<>();
        for (Fact f : facts) {
            switch (f.status()) {
                case "SUBMITTED" -> submitted++;
                case "CONFIRMED" -> confirmed++;
                case "NOT_APPLICABLE" -> na++;
                default -> { }
            }
            if (!f.missing()) continue;
            missing++;
            if ("PAYMENT".equals(f.targetType())) byLine.merge(f.lineId(), 1, Integer::sum);
            else obligationMissing++;
        }
        return new Summary(facts.size(), missing, submitted, confirmed, na, obligationMissing,
            Collections.unmodifiableMap(byLine));
    }
}
