package com.example.projtrack.auth.login;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Map;

/**
 * 로그인 설정 (pilot-auth-deploy.md A-4). local 프로필은 쓰지 않는다(X-Dev-User).
 * <pre>
 * auth:
 *   mode: none | ldap | fake     # none: 로그인 불가(503), fake: 개발·테스트 전용(prod 프로필에서는 시작 거부)
 *   ldap: { domain, url(ldaps:// 만, 공백으로 여러 개), root-dn, match: username | emp-no }
 *   lockout: { max-failures: 5, window: 10m, duration: 15m }
 *   fake-users: { 계정: 비밀번호 }   # fake 모드 전용
 * </pre>
 */
@ConfigurationProperties("auth")
public record AuthProperties(String mode, Ldap ldap, Lockout lockout, Map<String, String> fakeUsers) {

    public record Ldap(String domain, String url, String rootDn, String match) {}

    public record Lockout(Integer maxFailures, Duration window, Duration duration) {}

    public String effectiveMode() {
        return mode == null || mode.isBlank() ? "none" : mode.strip().toLowerCase();
    }

    /** AD 계정을 app_user와 잇는 방식: username(기본) | emp-no */
    public String match() {
        return ldap == null || ldap.match() == null || ldap.match().isBlank() ? "username" : ldap.match().strip();
    }

    public LoginThrottle throttle() {
        int max = lockout == null || lockout.maxFailures() == null ? 5 : lockout.maxFailures();
        Duration window = lockout == null || lockout.window() == null ? Duration.ofMinutes(10) : lockout.window();
        Duration duration = lockout == null || lockout.duration() == null ? Duration.ofMinutes(15) : lockout.duration();
        return new LoginThrottle(max, window, duration);
    }
}
