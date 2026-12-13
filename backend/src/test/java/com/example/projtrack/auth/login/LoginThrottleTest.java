package com.example.projtrack.auth.login;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** 로그인 잠금 규칙 (pilot-auth-deploy.md A-2, 결정 PD-4): 10분 안에 5회 실패 → 15분 거부 */
class LoginThrottleTest {

    static final Instant T0 = Instant.parse("2026-12-14T00:00:00Z");
    LoginThrottle throttle = new LoginThrottle(5, Duration.ofMinutes(10), Duration.ofMinutes(15));

    private void fail(String user, int times, Instant at) {
        for (int i = 0; i < times; i++) throttle.recordFailure(user, at);
    }

    @Test
    @DisplayName("4회 실패까지는 막지 않고, 5회째 실패하면 그때부터 15분 막는다")
    void locksAtFifth() {
        fail("kminj", 4, T0);
        assertThat(throttle.isLocked("kminj", T0)).isFalse();
        throttle.recordFailure("kminj", T0.plusSeconds(30));
        assertThat(throttle.isLocked("kminj", T0.plusSeconds(31))).isTrue();
        assertThat(throttle.isLocked("kminj", T0.plusSeconds(30).plus(Duration.ofMinutes(15)).minusSeconds(1))).isTrue();
        assertThat(throttle.isLocked("kminj", T0.plusSeconds(30).plus(Duration.ofMinutes(15)))).isFalse();
    }

    @Test
    @DisplayName("10분이 지난 실패는 세지 않는다")
    void windowSlides() {
        fail("kminj", 4, T0);
        throttle.recordFailure("kminj", T0.plus(Duration.ofMinutes(10)).plusSeconds(1));
        assertThat(throttle.isLocked("kminj", T0.plus(Duration.ofMinutes(11)))).isFalse();
    }

    @Test
    @DisplayName("성공하면 실패 횟수를 지운다. 잠금이 풀린 뒤에는 처음부터 다시 센다")
    void resetOnSuccessAndAfterLock() {
        fail("kminj", 4, T0);
        throttle.recordSuccess("kminj");
        fail("kminj", 4, T0.plusSeconds(10));
        assertThat(throttle.isLocked("kminj", T0.plusSeconds(11))).isFalse();

        fail("parkth", 5, T0);
        Instant after = T0.plus(Duration.ofMinutes(16));
        assertThat(throttle.isLocked("parkth", after)).isFalse();
        throttle.recordFailure("parkth", after);
        assertThat(throttle.isLocked("parkth", after)).isFalse();
    }

    @Test
    @DisplayName("계정 이름은 대소문자·앞뒤 공백을 무시하고, 계정끼리 섞이지 않는다")
    void keyNormalization() {
        fail(" KMinJ ", 5, T0);
        assertThat(throttle.isLocked("kminj", T0)).isTrue();
        assertThat(throttle.isLocked("parkth", T0)).isFalse();
    }
}
