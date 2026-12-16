package com.example.projtrack.wa.sync;

import com.example.projtrack.wa.client.WaCardTxn;
import com.example.projtrack.wa.client.WaClientException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 카드번호 뒤 4자리 자르기(A-3)와 거래 키(C-4). 금액·가맹점은 가상 값 */
class WaSyncKeyTest {

    private static WaCardTxn txn(String key, String merchant) {
        return new WaCardTxn(key, "4321", null, null, OffsetDateTime.parse("2026-12-01T10:00:00+09:00"), merchant,
            new BigDecimal("10000"), "결재완료", null);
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
}
