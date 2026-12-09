package com.example.projtrack.weekly;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** ISO 주차 계산 (월요일 시작, 예: 2026-W49). 순수 함수 */
public final class WeekCalculator {

    private static final Pattern WEEK = Pattern.compile("(\\d{4})-W(\\d{2})");

    private WeekCalculator() {}

    public static String weekOf(LocalDate date) {
        return String.format("%d-W%02d", date.get(IsoFields.WEEK_BASED_YEAR), date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
    }

    /** 주차의 월요일. 형식이 틀리거나 없는 주차(예: 2026-W54)면 IllegalArgumentException */
    public static LocalDate monday(String week) {
        Matcher m = week == null ? null : WEEK.matcher(week);
        if (m == null || !m.matches()) {
            throw new IllegalArgumentException("주차 형식은 2026-W49 입니다: " + week);
        }
        int year = Integer.parseInt(m.group(1));
        int no = Integer.parseInt(m.group(2));
        LocalDate jan4 = LocalDate.of(year, 1, 4);   // 1월 4일이 든 주가 1주차
        long maxWeek = LocalDate.of(year, 12, 28).get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
        if (no < 1 || no > maxWeek) {
            throw new IllegalArgumentException("없는 주차입니다: " + week);
        }
        return jan4.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(no - 1L);
    }

    /** 주차의 금요일 (보고 기준 마지막 근무일) */
    public static LocalDate friday(String week) {
        return monday(week).plusDays(4);
    }

    public static String previous(String week) {
        return weekOf(monday(week).minusWeeks(1));
    }
}
