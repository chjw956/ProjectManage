package com.example.projtrack.docqa.web;

import com.example.projtrack.docqa.DocQaProperties;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 사용자당 분당 질문 수 (`docqa.rate-limit`, 결정 T-4). 서버 메모리의 1분 창 — 파일럿은 서버 1대.
 * 0 이하면 제한하지 않는다.
 */
@Component
public class DocQaRateLimiter {

    static final Duration WINDOW = Duration.ofMinutes(1);

    private final DocQaProperties props;
    private final Clock clock;
    private final Map<Long, Deque<Instant>> calls = new ConcurrentHashMap<>();

    public DocQaRateLimiter(DocQaProperties props, Clock clock) {
        this.props = props;
        this.clock = clock;
    }

    /** 이번 질문을 받아도 되면 true (받은 것으로 센다) */
    public boolean tryAcquire(long userId) {
        int limit = props.rateLimit();
        if (limit <= 0) return true;
        Instant now = clock.instant();
        Deque<Instant> q = calls.computeIfAbsent(userId, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && !q.peekFirst().isAfter(now.minus(WINDOW))) q.pollFirst();
            if (q.size() >= limit) return false;
            q.addLast(now);
            return true;
        }
    }

    /** 테스트용 */
    void reset() {
        calls.clear();
    }
}
