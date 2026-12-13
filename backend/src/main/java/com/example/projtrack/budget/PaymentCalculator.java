package com.example.projtrack.budget;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * 예산 집행 계산 (calc-rules §4·§5, slice-budget.md §B). 순수 함수, DB 접근 없음.
 *
 * <ul>
 *   <li>상태·시기는 저장하지 않고 여기서 계산한다</li>
 *   <li>입력이 불완전한 항목(계획금액 미정, 집행 주체 미지정, 입력 확인 필요)은 금액 합계·월별에서 뺀다</li>
 *   <li>금액은 원 단위 그대로 다룬다. 백만원 변환·마스킹은 응답 변환({@code BudgetAmountMasker})에서 한다</li>
 * </ul>
 */
public final class PaymentCalculator {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private PaymentCalculator() {}

    public enum Status { PLANNED, PAID, DELAYED }

    public enum Timing { BEFORE, AFTER, UNCLASSIFIED }

    /**
     * 계산에 필요한 집행 항목 값.
     *
     * @param executorType null이면 미지정
     * @param checkFlag    "입력 확인 필요" 표시
     */
    public record Item(LocalDate plannedDate, BigDecimal plannedAmount,
                       LocalDate actualDate, BigDecimal actualAmount,
                       String executorType, boolean checkFlag) {

        public boolean incomplete() {
            return plannedAmount == null || executorType == null || checkFlag;
        }
    }

    /**
     * @param plannedTotal  완전한 항목의 계획금액 합 (원)
     * @param executedTotal 완전한 항목의 집행금액 합 (원)
     * @param delayed       지연 건수 (입력 완전성과 무관)
     * @param incompleteCount 입력이 불완전해 합계에서 뺀 항목 수
     */
    public record Summary(BigDecimal plannedTotal, BigDecimal executedTotal, int delayed,
                          int needsCheck, int plannedAmountMissing, int executorMissing, int incompleteCount) {}

    /**
     * 월별 소계·누계 한 행.
     *
     * @param planned  그 달 계획금액 (계획이 없는 달은 null)
     * @param executed 그 달 집행금액 (집행이 없는 달은 null)
     * @param remaining 누계 계획 − 누계 집행 (음수 허용)
     * @param cumRate  누계 집행 ÷ 누계 계획 % (누계 계획 0이면 null)
     */
    public record MonthRow(YearMonth month, BigDecimal planned, BigDecimal executed,
                           BigDecimal cumPlanned, BigDecimal cumExecuted, BigDecimal remaining,
                           BigDecimal cumRate, boolean baseEventMonth) {}

    /** 실집행일이 있으면 집행, 없고 오늘이 계획일을 지났으면 지연, 그 외 예정 */
    public static Status status(LocalDate plannedDate, LocalDate actualDate, LocalDate today) {
        if (actualDate != null) {
            return Status.PAID;
        }
        if (plannedDate != null && today.isAfter(plannedDate)) {
            return Status.DELAYED;
        }
        return Status.PLANNED;
    }

    /** 비교일(실집행일, 없으면 계획일) &lt; 기준일 → 설립 전, ≥ → 설립 후. 기준일·비교일이 없으면 미분류 */
    public static Timing timing(LocalDate plannedDate, LocalDate actualDate, LocalDate baseDate) {
        LocalDate compare = actualDate != null ? actualDate : plannedDate;
        if (baseDate == null || compare == null) {
            return Timing.UNCLASSIFIED;
        }
        return compare.isBefore(baseDate) ? Timing.BEFORE : Timing.AFTER;
    }

    /** 집행 ÷ 계획 % (소수 1자리). 계획이 0·null이면 null */
    public static BigDecimal rate(BigDecimal planned, BigDecimal executed) {
        if (planned == null || planned.signum() == 0) {
            return null;
        }
        BigDecimal exec = executed == null ? BigDecimal.ZERO : executed;
        return exec.multiply(HUNDRED).divide(planned, 1, RoundingMode.HALF_UP);
    }

    public static Summary summarize(List<Item> items, LocalDate today) {
        BigDecimal planned = BigDecimal.ZERO;
        BigDecimal executed = BigDecimal.ZERO;
        int delayed = 0, needsCheck = 0, amountMissing = 0, executorMissing = 0, incomplete = 0;
        for (Item i : items) {
            if (status(i.plannedDate(), i.actualDate(), today) == Status.DELAYED) delayed++;
            if (i.checkFlag()) needsCheck++;
            if (i.plannedAmount() == null) amountMissing++;
            if (i.executorType() == null) executorMissing++;
            if (i.incomplete()) {
                incomplete++;
                continue;
            }
            planned = planned.add(i.plannedAmount());
            if (i.actualAmount() != null) executed = executed.add(i.actualAmount());
        }
        return new Summary(planned, executed, delayed, needsCheck, amountMissing, executorMissing, incomplete);
    }

    /**
     * 첫 달부터 마지막 달까지 빈 달 없이 행을 만든다. 입력이 불완전한 항목은 뺀다.
     * 계획일이 없는 항목의 계획은 월에 넣을 수 없어 뺀다 (집행은 실집행일의 월에 넣는다).
     */
    public static List<MonthRow> monthly(List<Item> items, LocalDate baseDate) {
        TreeMap<YearMonth, BigDecimal> planned = new TreeMap<>();
        TreeMap<YearMonth, BigDecimal> executed = new TreeMap<>();
        for (Item i : items) {
            if (i.incomplete()) continue;
            if (i.plannedDate() != null) {
                planned.merge(YearMonth.from(i.plannedDate()), i.plannedAmount(), BigDecimal::add);
            }
            if (i.actualDate() != null && i.actualAmount() != null) {
                executed.merge(YearMonth.from(i.actualDate()), i.actualAmount(), BigDecimal::add);
            }
        }
        if (planned.isEmpty() && executed.isEmpty()) {
            return List.of();
        }
        YearMonth first = min(planned, executed);
        YearMonth last = max(planned, executed);
        YearMonth baseMonth = baseDate == null ? null : YearMonth.from(baseDate);

        List<MonthRow> rows = new ArrayList<>();
        BigDecimal cumPlanned = BigDecimal.ZERO;
        BigDecimal cumExecuted = BigDecimal.ZERO;
        for (YearMonth m = first; !m.isAfter(last); m = m.plusMonths(1)) {
            BigDecimal p = planned.get(m);
            BigDecimal e = executed.get(m);
            if (p != null) cumPlanned = cumPlanned.add(p);
            if (e != null) cumExecuted = cumExecuted.add(e);
            rows.add(new MonthRow(m, p, e, cumPlanned, cumExecuted, cumPlanned.subtract(cumExecuted),
                rate(cumPlanned, cumExecuted), m.equals(baseMonth)));
        }
        return rows;
    }

    private static YearMonth min(TreeMap<YearMonth, BigDecimal> a, TreeMap<YearMonth, BigDecimal> b) {
        if (a.isEmpty()) return b.firstKey();
        if (b.isEmpty()) return a.firstKey();
        return a.firstKey().isBefore(b.firstKey()) ? a.firstKey() : b.firstKey();
    }

    private static YearMonth max(TreeMap<YearMonth, BigDecimal> a, TreeMap<YearMonth, BigDecimal> b) {
        if (a.isEmpty()) return b.lastKey();
        if (b.isEmpty()) return a.lastKey();
        return a.lastKey().isAfter(b.lastKey()) ? a.lastKey() : b.lastKey();
    }
}
