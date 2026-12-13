package com.example.projtrack.gov;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

/**
 * 정부사업 의무 일정 계산 (slice-evidence.md §A·§B, 순수 함수).
 * 상태·D-day·알림 단계는 저장하지 않고 조회 시 계산한다.
 */
public final class ObligationCalculator {

    private ObligationCalculator() {}

    public enum Status { PENDING, DONE, OVERDUE }

    /** 마감 알림 단계 (기한까지 남은 일수), 먼 것부터 */
    public static final List<Integer> REMINDER_DAYS = List.of(30, 14, 7);

    /** 완료일 있음 → DONE, 없고 오늘 > 기한 → OVERDUE, 그 외 PENDING (기한 당일은 PENDING) */
    public static Status status(LocalDate deadline, LocalDate doneDate, LocalDate today) {
        if (doneDate != null) return Status.DONE;
        return today.isAfter(deadline) ? Status.OVERDUE : Status.PENDING;
    }

    /** 공통 D-day 규칙: 음수 = 남은 일수, 0 = 당일, 양수 = 지난 일수 */
    public static long dDay(LocalDate deadline, LocalDate today) {
        return ChronoUnit.DAYS.between(deadline, today);
    }

    /**
     * 오늘 보낼 알림 단계. 없으면 null.
     * 남은 일수 이상인 단계 중 가장 가까운(작은) 것 하나만 보낸다 — 서버가 꺼져 그날을 놓쳐도 다음 실행에서 한 번만.
     * 그 단계나 더 가까운 단계를 이미 보냈으면 보내지 않는다. 완료됐거나 기한이 지났으면 없음.
     */
    public static Integer reminderStage(LocalDate deadline, LocalDate doneDate, LocalDate today, Set<Integer> sent) {
        if (doneDate != null || today.isAfter(deadline)) return null;
        long daysLeft = ChronoUnit.DAYS.between(today, deadline);
        Integer nearest = null;
        for (int d : REMINDER_DAYS) {
            if (d >= daysLeft) nearest = d;
        }
        if (nearest == null) return null;
        int candidate = nearest;
        boolean alreadyCloser = sent.stream().anyMatch(s -> s <= candidate);
        return alreadyCloser ? null : candidate;
    }
}
