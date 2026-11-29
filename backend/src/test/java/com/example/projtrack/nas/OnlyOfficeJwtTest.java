package com.example.projtrack.nas;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OnlyOfficeJwtTest {

    private static final String SECRET = "test-secret-0123456789-abcdefghijklmnop";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-26T00:00:00Z"), ZoneId.of("Asia/Seoul"));

    private static OnlyOfficeJwt jwt(String secret) {
        return new OnlyOfficeJwt(new OnlyOfficeProperties("http://oo", "http://be", secret, List.of()),
            JsonMapper.builder().build(), CLOCK);
    }

    @Test
    @DisplayName("서명 → 검증 왕복")
    void roundTrip() {
        var j = jwt(SECRET);
        String token = j.sign(Map.of("key", "k1", "status", 2)).orElseThrow();
        assertThat(j.verify(token)).hasValueSatisfying(c -> {
            assertThat(c).containsEntry("key", "k1");
            assertThat(c.get("status")).isEqualTo(2);
        });
    }

    @Test
    @DisplayName("다른 비밀키로 서명한 토큰 → 거부")
    void wrongSecret() {
        String token = jwt("another-secret-0123456789-abcdefghijklmnop").sign(Map.of("key", "k1")).orElseThrow();
        assertThat(jwt(SECRET).verify(token)).isEmpty();
    }

    @Test
    @DisplayName("페이로드를 바꾼 토큰 → 거부")
    void tamperedPayload() {
        String token = jwt(SECRET).sign(Map.of("key", "k1")).orElseThrow();
        String[] p = token.split("\\.");
        String forged = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"key\":\"other\"}".getBytes(StandardCharsets.UTF_8));
        assertThat(jwt(SECRET).verify(p[0] + "." + forged + "." + p[2])).isEmpty();
    }

    @Test
    @DisplayName("alg=none 토큰 → 거부")
    void algNone() {
        var enc = Base64.getUrlEncoder().withoutPadding();
        String token = enc.encodeToString("{\"alg\":\"none\"}".getBytes()) + "."
            + enc.encodeToString("{\"key\":\"k1\"}".getBytes()) + ".";
        assertThat(jwt(SECRET).verify(token)).isEmpty();
    }

    @Test
    @DisplayName("만료(exp)된 토큰 → 거부, 미래 exp → 허용")
    void expiry() {
        var j = jwt(SECRET);
        long now = CLOCK.instant().getEpochSecond();
        assertThat(j.verify(j.sign(Map.of("exp", now - 1)).orElseThrow())).isEmpty();
        assertThat(j.verify(j.sign(Map.of("exp", now + 60)).orElseThrow())).isPresent();
    }

    @Test
    @DisplayName("서명하면 iat·exp가 들어간다 (기본 5분, 지정한 유효 시간)")
    void signAddsExpiry() {
        var j = jwt(SECRET);
        long now = CLOCK.instant().getEpochSecond();
        assertThat(j.verify(j.sign(Map.of("key", "k1")).orElseThrow()))
            .hasValueSatisfying(c -> {
                assertThat(((Number) c.get("iat")).longValue()).isEqualTo(now);
                assertThat(((Number) c.get("exp")).longValue()).isEqualTo(now + 300);
            });
        assertThat(j.verify(j.sign(Map.of("key", "k1"), java.time.Duration.ofHours(8)).orElseThrow()))
            .hasValueSatisfying(c -> assertThat(((Number) c.get("exp")).longValue()).isEqualTo(now + 8 * 3600));
    }

    @Test
    @DisplayName("exp가 없는 토큰 → 서명이 맞아도 거부")
    void missingExpRejected() throws Exception {
        var enc = Base64.getUrlEncoder().withoutPadding();
        String input = enc.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8))
            + "." + enc.encodeToString("{\"key\":\"k1\"}".getBytes(StandardCharsets.UTF_8));
        var mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String token = input + "." + enc.encodeToString(mac.doFinal(input.getBytes(StandardCharsets.UTF_8)));

        assertThat(jwt(SECRET).verify(token)).isEmpty();
    }

    @Test
    @DisplayName("{payload: {...}}로 감싼 헤더 토큰 → 안쪽 클레임 반환")
    void unwrapsPayload() {
        var j = jwt(SECRET);
        String token = j.sign(Map.of("payload", Map.of("url", "http://be/api/files/stream?key=k1"))).orElseThrow();
        assertThat(j.verify(token)).hasValueSatisfying(c -> assertThat(c).containsKey("url"));
    }

    @Test
    @DisplayName("비밀키가 없거나 짧으면 비활성: 서명 없음, 검증은 항상 실패")
    void disabledWithoutSecret() {
        String valid = jwt(SECRET).sign(Map.of("key", "k1")).orElseThrow();
        for (String s : new String[]{null, "", "short"}) {
            var j = jwt(s);
            assertThat(j.enabled()).isFalse();
            assertThat(j.sign(Map.of("key", "k1"))).isEmpty();
            assertThat(j.verify(valid)).isEmpty();
        }
    }

    @Test
    @DisplayName("형식이 깨진 토큰 → 예외 없이 거부")
    void malformed() {
        assertThat(jwt(SECRET).verify("abc")).isEmpty();
        assertThat(jwt(SECRET).verify("a.b.c")).isEmpty();
        assertThat(jwt(SECRET).verify(null)).isEmpty();
    }
}
