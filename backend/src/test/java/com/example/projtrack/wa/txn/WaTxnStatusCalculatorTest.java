package com.example.projtrack.wa.txn;

import com.example.projtrack.wa.txn.WaTxnStatusCalculator.Action;
import com.example.projtrack.wa.txn.WaTxnStatusCalculator.Snapshot;
import com.example.projtrack.wa.txn.WaTxnStatusCalculator.Stage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 법인카드 거래 집행 단계·집행 항목 처리·예정액 (slice-wa.md §E, 순수 함수). 금액은 가상 값 */
class WaTxnStatusCalculatorTest {

    private static final LocalDate D = LocalDate.of(2026, 12, 1);

    @Test
    @DisplayName("단계: 미매칭 → UNMATCHED, 결재 전 → 예정, 결재완료 → 확정, 반려·취소 → 제외 (미매칭이 먼저)")
    void stage() {
        assertThat(WaTxnStatusCalculator.stage(false, "APPROVED")).isEqualTo(Stage.UNMATCHED);
        assertThat(WaTxnStatusCalculator.stage(true, "PENDING")).isEqualTo(Stage.PLANNED);
        assertThat(WaTxnStatusCalculator.stage(true, "APPROVED")).isEqualTo(Stage.CONFIRMED);
        assertThat(WaTxnStatusCalculator.stage(true, "REJECTED")).isEqualTo(Stage.EXCLUDED);
        assertThat(WaTxnStatusCalculator.stage(true, "CANCELED")).isEqualTo(Stage.EXCLUDED);
    }

    private static Snapshot snap(boolean matched, String status, boolean payment, boolean checkFlag, long txnAmount, long payAmount,
                                 LocalDate payDate) {
        return new Snapshot(matched, status, BigDecimal.valueOf(txnAmount), D, payment,
            payment ? BigDecimal.valueOf(payAmount) : null, payment ? payDate : null, checkFlag);
    }

    @Test
    @DisplayName("집행 항목: 매칭+결재완료+없음 → 만든다. 미매칭이거나 결재 전이면 아무것도 안 한다")
    void create() {
        assertThat(WaTxnStatusCalculator.action(snap(true, "APPROVED", false, false, 1000, 0, null))).isEqualTo(Action.CREATE);
        assertThat(WaTxnStatusCalculator.action(snap(false, "APPROVED", false, false, 1000, 0, null))).isEqualTo(Action.NONE);
        assertThat(WaTxnStatusCalculator.action(snap(true, "PENDING", false, false, 1000, 0, null))).isEqualTo(Action.NONE);
        assertThat(WaTxnStatusCalculator.action(snap(true, "CANCELED", false, false, 1000, 0, null))).isEqualTo(Action.NONE);
    }

    @Test
    @DisplayName("집행 항목이 있는데 결재완료가 아니게 되면 입력 확인을 켠다(지우지 않는다). 이미 켜져 있으면 다시 하지 않는다")
    void flag() {
        assertThat(WaTxnStatusCalculator.action(snap(true, "CANCELED", true, false, 1000, 1000, D))).isEqualTo(Action.FLAG);
        assertThat(WaTxnStatusCalculator.action(snap(true, "REJECTED", true, false, 1000, 1000, D))).isEqualTo(Action.FLAG);
        assertThat(WaTxnStatusCalculator.action(snap(true, "PENDING", true, false, 1000, 1000, D))).isEqualTo(Action.FLAG);
        assertThat(WaTxnStatusCalculator.action(snap(true, "CANCELED", true, true, 1000, 1000, D))).isEqualTo(Action.NONE);
    }

    @Test
    @DisplayName("결재완료 거래의 금액·사용일이 WA에서 바뀌면 집행 항목을 고친다. 같으면 아무것도 안 한다")
    void sync() {
        assertThat(WaTxnStatusCalculator.action(snap(true, "APPROVED", true, false, 1200, 1000, D))).isEqualTo(Action.UPDATE);
        assertThat(WaTxnStatusCalculator.action(snap(true, "APPROVED", true, false, 1000, 1000, D.plusDays(1)))).isEqualTo(Action.UPDATE);
        assertThat(WaTxnStatusCalculator.action(new Snapshot(true, "APPROVED", new BigDecimal("1000"), D, true,
            new BigDecimal("1000.00"), D, false))).isEqualTo(Action.NONE);
    }

    @Test
    @DisplayName("예정액: 매칭된 결재 전 거래 중 집행 항목이 없는 것만 비목별로 더한다. 결재완료·반려·미매칭·집행 항목 있음은 빼고, 음수(취소분)도 더한다")
    void pending() {
        var r = WaTxnStatusCalculator.pending(List.of(
            new WaTxnStatusCalculator.Pending(1L, "PENDING", false, new BigDecimal("300000")),
            new WaTxnStatusCalculator.Pending(1L, "PENDING", false, new BigDecimal("-50000")),
            new WaTxnStatusCalculator.Pending(2L, "PENDING", false, new BigDecimal("70000")),
            new WaTxnStatusCalculator.Pending(null, "PENDING", false, new BigDecimal("10000")),   // 사내 사업(비목 없음)
            new WaTxnStatusCalculator.Pending(1L, "APPROVED", false, new BigDecimal("999")),
            new WaTxnStatusCalculator.Pending(1L, "REJECTED", false, new BigDecimal("999")),
            new WaTxnStatusCalculator.Pending(1L, "PENDING", true, new BigDecimal("999"))));
        assertThat(r.byLine()).containsEntry(1L, new BigDecimal("250000")).containsEntry(2L, new BigDecimal("70000"))
            .doesNotContainKey(null);
        assertThat(r.total()).isEqualByComparingTo("330000");
        assertThat(r.count()).isEqualTo(4);
    }

    @Test
    @DisplayName("예정액이 없으면 합계 0, 건수 0")
    void pendingEmpty() {
        var r = WaTxnStatusCalculator.pending(List.of());
        assertThat(r.total()).isEqualByComparingTo("0");
        assertThat(r.count()).isZero();
        assertThat(r.byLine()).isEmpty();
    }
}
