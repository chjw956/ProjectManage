package com.example.projtrack.gov;

import com.example.projtrack.budget.PaymentCalculator;

import java.math.BigDecimal;
import java.util.*;

/**
 * 비목별 집행 (slice-budget.md §E, 순수 함수).
 * 비목 집행액 = 그 비목에 연결된 <b>집행된</b> 항목의 집행금액 합. 입력이 불완전한 항목은 예산 화면 합계와 같이 뺀다.
 */
public final class GovGrantCalculator {

    private GovGrantCalculator() {}

    /** 비목: ID와 예산(원) */
    public record Line(Long lineId, BigDecimal budget) {}

    /** 실집행이 있는 집행 항목: 연결 비목(없으면 null), 집행금액(원), 입력 불완전 여부 */
    public record Paid(Long budgetLineId, BigDecimal actualAmount, boolean incomplete) {}

    /**
     * @param pending           집행 예정액: 매칭된 결재 전 법인카드 거래 (slice-wa.md §E, WA-b)
     * @param expectedRemaining 예상 잔액 = 예산 − 집행 − 예정 (음수 허용)
     */
    public record LineRow(Long lineId, BigDecimal budget, BigDecimal executed, BigDecimal remaining,
                          BigDecimal rate, int paidCount, BigDecimal pending, BigDecimal expectedRemaining) {}

    /**
     * @param unlinkedCount 비목에 연결되지 않은 집행 건수 (불완전 항목 포함)
     * @param excludedCount 비목에 연결됐지만 입력이 불완전해 집행액에서 뺀 건수
     * @param mismatch      비목 예산 합계 ≠ 정부출연금 + 기업부담금 (협약 금액이 모두 미정이면 false)
     */
    public record Result(List<LineRow> rows, BigDecimal budgetTotal, BigDecimal executedTotal,
                         BigDecimal remainingTotal, BigDecimal rate, int unlinkedCount, int excludedCount,
                         boolean mismatch, BigDecimal pendingTotal, BigDecimal expectedRemainingTotal) {}

    public static Result compute(List<Line> lines, List<Paid> paid, BigDecimal govAmount, BigDecimal companyAmount) {
        return compute(lines, paid, Map.of(), govAmount, companyAmount);
    }

    /**
     * @param pendingByLine 비목별 집행 예정액 ({@code WaTxnStatusCalculator.pending}). 없는 비목의 값은 무시한다
     */
    public static Result compute(List<Line> lines, List<Paid> paid, Map<Long, BigDecimal> pendingByLine,
                                 BigDecimal govAmount, BigDecimal companyAmount) {
        Set<Long> ids = new HashSet<>();
        lines.forEach(l -> ids.add(l.lineId()));
        Map<Long, BigDecimal> executed = new HashMap<>();
        Map<Long, Integer> counts = new HashMap<>();
        int unlinked = 0;
        int excluded = 0;
        for (Paid p : paid) {
            if (p.budgetLineId() == null || !ids.contains(p.budgetLineId())) {
                unlinked++;
            } else if (p.incomplete() || p.actualAmount() == null) {
                excluded++;
            } else {
                executed.merge(p.budgetLineId(), p.actualAmount(), BigDecimal::add);
                counts.merge(p.budgetLineId(), 1, Integer::sum);
            }
        }

        List<LineRow> rows = new ArrayList<>();
        BigDecimal budgetTotal = BigDecimal.ZERO;
        BigDecimal executedTotal = BigDecimal.ZERO;
        BigDecimal pendingTotal = BigDecimal.ZERO;
        for (Line l : lines) {
            BigDecimal budget = l.budget() == null ? BigDecimal.ZERO : l.budget();
            BigDecimal ex = executed.getOrDefault(l.lineId(), BigDecimal.ZERO);
            BigDecimal pend = pendingByLine.getOrDefault(l.lineId(), BigDecimal.ZERO);
            rows.add(new LineRow(l.lineId(), budget, ex, budget.subtract(ex), PaymentCalculator.rate(budget, ex),
                counts.getOrDefault(l.lineId(), 0), pend, budget.subtract(ex).subtract(pend)));
            budgetTotal = budgetTotal.add(budget);
            executedTotal = executedTotal.add(ex);
            pendingTotal = pendingTotal.add(pend);
        }

        boolean mismatch = (govAmount != null || companyAmount != null)
            && budgetTotal.compareTo(nz(govAmount).add(nz(companyAmount))) != 0;
        return new Result(rows, budgetTotal, executedTotal, budgetTotal.subtract(executedTotal),
            PaymentCalculator.rate(budgetTotal, executedTotal), unlinked, excluded, mismatch,
            pendingTotal, budgetTotal.subtract(executedTotal).subtract(pendingTotal));
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
