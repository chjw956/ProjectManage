package com.example.projtrack.auth.login;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 로그인 실패 잠금 (pilot-auth-deploy.md A-2, 결정 PD-4). 같은 계정이 {@code window} 안에 {@code maxFailures}번 실패하면
 * 마지막 실패부터 {@code lockDuration} 동안 거부한다. AD 계정 잠금보다 먼저 막아 AD가 잠기지 않게 한다.
 * 서버 메모리에 둔다(서버 1대, 재시작하면 초기화). 시각은 호출자가 넘긴다(테스트 가능).
 */
public class LoginThrottle {

    private final int maxFailures;
    private final Duration window;
    private final Duration lockDuration;

    private record State(Deque<Instant> failures, Instant lockedUntil) {}

    private final Map<String, State> states = new ConcurrentHashMap<>();

    public LoginThrottle(int maxFailures, Duration window, Duration lockDuration) {
        if (maxFailures < 1) throw new IllegalArgumentException("maxFailures >= 1");
        this.maxFailures = maxFailures;
        this.window = window;
        this.lockDuration = lockDuration;
    }

    public boolean isLocked(String username, Instant now) {
        State s = states.get(key(username));
        return s != null && s.lockedUntil() != null && now.isBefore(s.lockedUntil());
    }

    public void recordFailure(String username, Instant now) {
        states.compute(key(username), (k, s) -> {
            Deque<Instant> failures = new ArrayDeque<>();
            if (s != null && (s.lockedUntil() == null || now.isBefore(s.lockedUntil()))) {
                failures.addAll(s.failures());
            }
            failures.addLast(now);
            Instant cutoff = now.minus(window);
            while (!failures.isEmpty() && failures.peekFirst().isBefore(cutoff)) {
                failures.removeFirst();
            }
            Instant lockedUntil = s != null && s.lockedUntil() != null && now.isBefore(s.lockedUntil())
                ? s.lockedUntil() : null;
            if (failures.size() >= maxFailures) {
                lockedUntil = now.plus(lockDuration);
                failures.clear();
            }
            return new State(failures, lockedUntil);
        });
    }

    public void recordSuccess(String username) {
        states.remove(key(username));
    }

    static String key(String username) {
        return username == null ? "" : username.strip().toLowerCase(Locale.ROOT);
    }
}
