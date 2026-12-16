package com.example.projtrack.docqa.web;

import com.example.projtrack.docqa.DocQaProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 사용자당 분당 질문 수 (결정 T-4) */
class DocQaRateLimiterTest {

    static final class MovableClock extends Clock {
        Instant now = Instant.parse("2026-12-16T01:00:00Z");

        @Override public ZoneId getZone() { return ZoneId.of("Asia/Seoul"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private static DocQaProperties props(int limit) {
        return new DocQaProperties(true, false, null, List.of(), List.of(), limit, List.of(), null);
    }

    @Test
    @DisplayName("1분 안에 상한까지 받고, 가장 오래된 질문이 1분을 넘기면 다시 받는다. 사용자마다 따로 센다")
    void window() {
        MovableClock clock = new MovableClock();
        DocQaRateLimiter limiter = new DocQaRateLimiter(props(2), clock);
        assertThat(limiter.tryAcquire(1)).isTrue();
        clock.now = clock.now.plusSeconds(30);
        assertThat(limiter.tryAcquire(1)).isTrue();
        assertThat(limiter.tryAcquire(1)).isFalse();
        assertThat(limiter.tryAcquire(2)).isTrue();

        clock.now = clock.now.plus(Duration.ofSeconds(30));   // 첫 질문이 정확히 1분 전
        assertThat(limiter.tryAcquire(1)).isTrue();
        assertThat(limiter.tryAcquire(1)).isFalse();
    }

    @Test
    @DisplayName("0 이하면 제한하지 않는다")
    void unlimited() {
        DocQaRateLimiter limiter = new DocQaRateLimiter(props(0), new MovableClock());
        for (int i = 0; i < 100; i++) assertThat(limiter.tryAcquire(1)).isTrue();
    }
}
