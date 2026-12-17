package com.example.projtrack.wa.draft;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DraftRulesTest {

    @Test
    @DisplayName("결재완료·연결·비목(정부사업)·적요·세목이 모두 있고 기안이 없어야 기안할 수 있다")
    void block() {
        assertThat(DraftRules.block(true, "APPROVED", true, 1L, "적요", "세목", null)).isNull();
        assertThat(DraftRules.block(true, "APPROVED", false, null, "적요", "세목", null)).isNull();   // 사내는 비목 없음
        assertThat(DraftRules.block(true, "APPROVED", true, 1L, "적요", "세목", 9L)).contains("이미");
        assertThat(DraftRules.block(false, "APPROVED", true, 1L, "적요", "세목", null)).contains("연결");
        assertThat(DraftRules.block(true, "PENDING", true, 1L, "적요", "세목", null)).contains("결재완료");
        assertThat(DraftRules.block(true, "APPROVED", true, null, "적요", "세목", null)).contains("비목");
        assertThat(DraftRules.block(true, "APPROVED", true, 1L, " ", "세목", null)).contains("적요");
        assertThat(DraftRules.block(true, "APPROVED", true, 1L, "적요", null, null)).contains("세목");
    }

    @Test
    @DisplayName("상태 이동: 예약 → 올라감·취소, 올라감 → 결재완료·반려. 그 외는 안 된다")
    void moves() {
        assertThat(DraftRules.canMove("PENDING", "DRAFTED")).isTrue();
        assertThat(DraftRules.canMove("PENDING", "CANCELED")).isTrue();
        assertThat(DraftRules.canMove("DRAFTED", "APPROVED")).isTrue();
        assertThat(DraftRules.canMove("DRAFTED", "REJECTED")).isTrue();
        assertThat(DraftRules.canMove("DRAFTED", "CANCELED")).isFalse();
        assertThat(DraftRules.canMove("PENDING", "APPROVED")).isFalse();
        assertThat(DraftRules.canMove("APPROVED", "REJECTED")).isFalse();
        assertThat(DraftRules.canMove("REJECTED", "DRAFTED")).isFalse();
        assertThat(DraftRules.LOCKING).containsExactlyInAnyOrder("PENDING", "DRAFTED", "APPROVED");
    }
}
