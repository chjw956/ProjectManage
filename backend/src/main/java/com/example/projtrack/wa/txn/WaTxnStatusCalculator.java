package com.example.projtrack.wa.txn;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 법인카드 거래의 집행 단계와 집행 항목 처리 (slice-wa.md §E, 순수 함수). 단계는 저장하지 않고 계산한다.
 *
 * <ul>
 *   <li>단계: 미매칭 / 집행 예정(결재 전) / 집행 확정(결재완료) / 제외(반려·취소). 증적 완료는 WA-c</li>
 *   <li>집행 항목: 매칭 + 결재완료면 만든다. 생긴 뒤 결재완료가 아니게 되면 지우지 않고 입력 확인을 켠다(합계에서 빠짐)</li>
 *   <li>예정액: 매칭된 결재 전 거래 중 집행 항목이 없는 것의 합 (예상 잔액 = 예산 − 확정 − 예정)</li>
 * </ul>
 */
public final class WaTxnStatusCalculator {

    private WaTxnStatusCalculator() {}

    public enum Stage { UNMATCHED, PLANNED, CONFIRMED, EXCLUDED }

    public enum Action { NONE, CREATE, UPDATE, FLAG }

    public static Stage stage(boolean matched, String waStatus) {
        if (!matched) return Stage.UNMATCHED;
        return switch (waStatus) {
            case "PENDING" -> Stage.PLANNED;
            case "APPROVED" -> Stage.CONFIRMED;
            default -> Stage.EXCLUDED;
        };
    }

    /**
     * 거래와 연결된 집행 항목의 지금 상태.
     *
     * @param paymentAmount 집행 항목 집행금액 (없으면 null)
     * @param paymentDate   집행 항목 실집행일
     * @param checkFlag     집행 항목 입력 확인 표시
     */
    public record Snapshot(boolean matched, String waStatus, BigDecimal amount, LocalDate usedOn, boolean hasPayment,
                           BigDecimal paymentAmount, LocalDate paymentDate, boolean checkFlag) {}

    public static Action action(Snapshot s) {
        if (!s.matched()) return Action.NONE;
        boolean approved = "APPROVED".equals(s.waStatus());
        if (!s.hasPayment()) return approved ? Action.CREATE : Action.NONE;
        if (!approved) return s.checkFlag() ? Action.NONE : Action.FLAG;
        boolean same = s.paymentAmount() != null && s.paymentAmount().compareTo(s.amount()) == 0
            && Objects.equals(s.paymentDate(), s.usedOn());
        return same ? Action.NONE : Action.UPDATE;
    }

    /** 매칭된 거래 한 건 (비목 없음 = 사내 사업) */
    public record Pending(Long budgetLineId, String waStatus, boolean hasPayment, BigDecimal amount) {}

    /** @param byLine 비목별 예정액 (비목 없는 거래는 total에만) */
    public record PendingResult(Map<Long, BigDecimal> byLine, BigDecimal total, int count) {}

    public static PendingResult pending(List<Pending> txns) {
        Map<Long, BigDecimal> byLine = new HashMap<>();
        BigDecimal total = BigDecimal.ZERO;
        int count = 0;
        for (Pending t : txns) {
            if (!"PENDING".equals(t.waStatus()) || t.hasPayment() || t.amount() == null) continue;
            total = total.add(t.amount());
            count++;
            if (t.budgetLineId() != null) byLine.merge(t.budgetLineId(), t.amount(), BigDecimal::add);
        }
        return new PendingResult(byLine, total, count);
    }
}
