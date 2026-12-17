package com.example.projtrack.wa.sync;

import com.example.projtrack.wa.client.WaCardTxn;
import com.example.projtrack.wa.client.WaClientException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 카드번호 뒤 4자리 자르기(A-3)와 거래 키(C-4). 금액·가맹점은 가상 값 */
class WaSyncKeyTest {

    private static WaCardTxn txn(String key, String merchant) {
        return WaCardTxn.of(key, "4321", null, null, LocalDate.of(2026, 12, 1), merchant, new BigDecimal("10000"), "결재완료", null);
    }

    private static WaCardTxn approved(String approvalNo) {
        return new WaCardTxn(null, approvalNo, "4321", null, null, LocalDate.of(2026, 12, 1), "가상 하이패스",
            new BigDecimal("4000.00"), null, "KRW", "CC", null, null, null, null);
    }

    @Test
    @DisplayName("전체 카드번호가 와도 숫자만 남겨 뒤 4자리만 쓴다")
    void onlyLast4() {
        assertThat(WaSyncService.onlyLast4("1111-2222-3333-4321")).isEqualTo("4321");
        assertThat(WaSyncService.onlyLast4("****4321")).isEqualTo("4321");
        assertThatThrownBy(() -> WaSyncService.onlyLast4("12")).isInstanceOf(WaClientException.class);
    }

    @Test
    @DisplayName("WA 거래 ID가 있으면 그대로, 없으면 해시 키. 같은 값이 한 번에 두 번 오면 순번을 붙인다")
    void key() {
        Map<String, Integer> seen = new HashMap<>();
        assertThat(WaSyncService.key(txn("T-1", "가상상점"), "4321", seen)).isEqualTo("T-1");
        String a = WaSyncService.key(txn(null, "가상상점"), "4321", seen);
        String b = WaSyncService.key(txn(null, "가상상점"), "4321", seen);
        String c = WaSyncService.key(txn(null, "다른 가상상점"), "4321", seen);
        assertThat(a).startsWith("H:").hasSize(42);
        assertThat(b).isEqualTo(a + "#2");
        assertThat(c).isNotEqualTo(a);
        // 다음 수집(새 seen)에서도 같은 키
        assertThat(WaSyncService.key(txn(null, "가상상점"), "4321", new HashMap<>())).isEqualTo(a);
    }

    @Test
    @DisplayName("거래 ID가 없으면 뒤 4자리 + 사용일 + 승인번호 (C-15). 같은 날 같은 금액·가맹점이어도 승인번호가 다르면 다른 키")
    void approvalKey() {
        Map<String, Integer> seen = new HashMap<>();
        assertThat(WaSyncService.key(approved(" 7941000123 "), "4321", seen)).isEqualTo("M:4321:20261201:7941000123");
        assertThat(WaSyncService.key(approved("7941000124"), "4321", seen)).isEqualTo("M:4321:20261201:7941000124");
        // 승인번호가 없으면 해시 (사용일 기준)
        assertThat(WaSyncService.key(approved(null), "4321", seen)).startsWith("H:");
    }
}
