package com.example.projtrack.template;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 사업 템플릿 일정 계산 (순수 함수, slice-admin.md §E).
 *
 * <ul>
 *   <li>날짜 = 기준점(START: 협약 시작일, END: 협약 종료일) + 오프셋(일)</li>
 *   <li>종료일 = 시작일 + 기간(개월) − 1일</li>
 *   <li>공정·Task는 시작·종료, 마일스톤·의무 일정은 시작 오프셋 한 날짜, 비목은 날짜 없음</li>
 *   <li>Task가 상위 공정 기간을 넘으면 공정 기간을 Task까지 늘린다</li>
 * </ul>
 */
public final class TemplateCalculator {

    public static final int MAX_MONTHS = 120;

    private TemplateCalculator() {}

    /** @param id 항목 식별자, parentId TASK의 상위 공정, startOffset·endOffset 일 */
    public record Spec(Long id, String kind, Long parentId, String anchor, Integer startOffset, Integer endOffset) {}

    public record Dates(LocalDate start, LocalDate end) {}

    public static LocalDate endDate(LocalDate start, int months) {
        if (months < 1 || months > MAX_MONTHS) {
            throw new IllegalArgumentException("기간은 1~" + MAX_MONTHS + "개월입니다.");
        }
        return start.plusMonths(months).minusDays(1);
    }

    public static LocalDate resolve(String anchor, int offset, LocalDate start, LocalDate end) {
        return switch (anchor) {
            case "START" -> start.plusDays(offset);
            case "END" -> end.plusDays(offset);
            default -> throw new IllegalArgumentException("알 수 없는 기준점: " + anchor);
        };
    }

    public static Map<Long, Dates> schedule(List<Spec> specs, LocalDate start, LocalDate end) {
        Map<Long, Dates> out = new HashMap<>();
        for (Spec s : specs) {
            if ("BUDGET_LINE".equals(s.kind())) continue;
            int so = s.startOffset() == null ? 0 : s.startOffset();
            LocalDate from = resolve(s.anchor(), so, start, end);
            LocalDate to = from;
            if (("PROCESS".equals(s.kind()) || "TASK".equals(s.kind())) && s.endOffset() != null) {
                to = resolve(s.anchor(), s.endOffset(), start, end);
                if (to.isBefore(from)) {
                    throw new IllegalArgumentException("종료가 시작보다 앞섭니다 (항목 " + s.id() + ")");
                }
            }
            out.put(s.id(), new Dates(from, to));
        }
        // 공정 기간을 하위 Task까지 늘린다
        for (Spec s : specs) {
            if (!"TASK".equals(s.kind()) || s.parentId() == null) continue;
            Dates parent = out.get(s.parentId());
            Dates task = out.get(s.id());
            if (parent == null || task == null) continue;
            out.put(s.parentId(), new Dates(
                task.start().isBefore(parent.start()) ? task.start() : parent.start(),
                task.end().isAfter(parent.end()) ? task.end() : parent.end()));
        }
        return out;
    }

    /** 기준일에서 날짜까지 일수 (기존 사업에서 템플릿 만들기) */
    public static int offset(LocalDate base, LocalDate date) {
        return (int) ChronoUnit.DAYS.between(base, date);
    }
}
