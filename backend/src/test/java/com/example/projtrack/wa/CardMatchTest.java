package com.example.projtrack.wa;

import com.example.projtrack.wa.card.CardMatch;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 거래가 등록 카드의 것인지 (slice-wa.md §D-1, 결정 C-2·C-3). 사번은 가상 값 */
class CardMatchTest {

    @Test
    @DisplayName("뒤 4자리가 다르면 아니다")
    void differentLast4() {
        assertThat(CardMatch.belongs("1234", 1L, Set.of("V001"), "9999", "V001", true)).isFalse();
    }

    @Test
    @DisplayName("소지자 카드: 소지자의 사번(겸직 사번 포함)이면 맞고, 다른 사람이면 아니다")
    void holderCard() {
        assertThat(CardMatch.belongs("1234", 1L, Set.of("V001", "PV001"), "1234", "PV001", true)).isTrue();
        assertThat(CardMatch.belongs("1234", 1L, Set.of("V001"), "1234", "V777", true)).isFalse();
        assertThat(CardMatch.belongs("1234", 1L, null, "1234", "V001", true)).isFalse();
    }

    @Test
    @DisplayName("공용 카드, 응답에 소지자가 없거나 소지자 확인을 끈 설정이면 뒤 4자리만 본다")
    void last4Only() {
        assertThat(CardMatch.belongs("1234", null, null, "1234", "V777", true)).isTrue();
        assertThat(CardMatch.belongs("1234", 1L, Set.of("V001"), "1234", null, true)).isTrue();
        assertThat(CardMatch.belongs("1234", 1L, Set.of("V001"), "1234", "V777", false)).isTrue();
    }
}
