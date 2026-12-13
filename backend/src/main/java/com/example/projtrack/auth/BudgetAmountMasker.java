package com.example.projtrack.auth;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 예산 금액 응답 변환 헬퍼. 예산 API는 금액을 반드시 이 헬퍼를 거쳐 반환한다.
 *
 * <ul>
 *   <li>집행률은 마스킹 전에 원 금액으로 계산한다 (계획 총액 0·null이면 null, calc-rules §5)</li>
 *   <li>금액 조회 권한이 없으면 금액은 null, {@code amountMasked = true}, 집행률만 노출</li>
 *   <li>원 → 백만원 변환은 여기(응답 변환)에서만 한다</li>
 * </ul>
 */
public final class BudgetAmountMasker {

    private static final BigDecimal MILLION = new BigDecimal("1000000");
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private BudgetAmountMasker() {}

    /**
     * @param plannedMillion  계획 금액 (백만원, 반올림 정수)
     * @param executedMillion 집행 금액 (백만원, 반올림 정수)
     * @param executionRate   집행률 % (소수 1자리)
     */
    public record AmountView(
        BigDecimal plannedMillion,
        BigDecimal executedMillion,
        BigDecimal executionRate,
        boolean amountMasked
    ) {}

    /**
     * @param planned       계획 금액 (원)
     * @param executed      집행 금액 (원, null이면 0)
     * @param canViewAmount {@code ProjectAccessChecker.canViewBudgetAmount} 결과
     */
    public static AmountView view(BigDecimal planned, BigDecimal executed, boolean canViewAmount) {
        BigDecimal exec = executed == null ? BigDecimal.ZERO : executed;
        BigDecimal rate = (planned == null || planned.signum() == 0)
            ? null
            : exec.multiply(HUNDRED).divide(planned, 1, RoundingMode.HALF_UP);

        if (!canViewAmount) {
            return new AmountView(null, null, rate, true);
        }
        return new AmountView(toMillion(planned), toMillion(executed), rate, false);
    }

    /** 금액 하나를 백만원(반올림 정수)으로. 권한이 없거나 값이 없으면 null */
    public static BigDecimal million(BigDecimal won, boolean canViewAmount) {
        return canViewAmount ? toMillion(won) : null;
    }

    /** 원 금액 그대로 (수정 폼용). 권한이 없으면 null */
    public static BigDecimal won(BigDecimal won, boolean canViewAmount) {
        return canViewAmount ? won : null;
    }

    private static BigDecimal toMillion(BigDecimal won) {
        return won == null ? null : won.divide(MILLION, 0, RoundingMode.HALF_UP);
    }
}
