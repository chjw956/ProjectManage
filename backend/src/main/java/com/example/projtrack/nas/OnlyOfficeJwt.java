package com.example.projtrack.nas;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * OnlyOffice 문서 서버와 주고받는 JWT (HS256). JDK Mac + Jackson으로 구현해 새 의존성을 두지 않는다.
 *
 * <ul>
 *   <li>비밀키가 없거나 32바이트 미만이면 비활성: 서명하지 않고, 검증은 항상 실패(fail-closed)</li>
 *   <li>alg는 HS256만 허용 ("none" 등 거부)</li>
 *   <li>서명하는 모든 토큰에 iat·exp를 넣고, 검증 시 <b>exp가 없거나 지난 토큰은 거부</b>한다
 *       (OnlyOffice 문서 서버가 보내는 토큰에도 exp가 들어 있다: services.CoAuthoring.token.outbox.expires)</li>
 * </ul>
 */
@Slf4j
@Component
public class OnlyOfficeJwt {

    private static final int MIN_SECRET_BYTES = 32;
    private static final String HEADER_JSON = "{\"alg\":\"HS256\",\"typ\":\"JWT\"}";
    private static final Base64.Encoder ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DEC = Base64.getUrlDecoder();

    private final byte[] secret;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public OnlyOfficeJwt(OnlyOfficeProperties props, ObjectMapper objectMapper, Clock clock) {
        String s = props.jwtSecret();
        byte[] bytes = s == null ? new byte[0] : s.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_SECRET_BYTES) {
            log.warn("onlyoffice.jwt-secret이 없거나 {}바이트 미만입니다. OnlyOffice 문서 서버 요청(다운로드·저장)을 모두 거부합니다.",
                MIN_SECRET_BYTES);
            bytes = null;
        }
        this.secret = bytes;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public boolean enabled() {
        return secret != null;
    }

    /** 기본 유효 시간 (테스트·짧은 용도). */
    public static final Duration DEFAULT_TTL = Duration.ofMinutes(5);

    /** 페이로드를 서명한 토큰 (유효 시간 {@link #DEFAULT_TTL}). 비활성이면 empty. */
    public Optional<String> sign(Object payload) {
        return sign(payload, DEFAULT_TTL);
    }

    /**
     * 페이로드에 iat·exp를 더해 서명한다. 페이로드에 exp가 이미 있으면 그 값을 쓴다.
     * 비활성이면 empty.
     */
    public Optional<String> sign(Object payload, Duration ttl) {
        if (!enabled()) return Optional.empty();
        Map<String, Object> claims = new LinkedHashMap<>(
            objectMapper.convertValue(payload, new TypeReference<Map<String, Object>>() {}));
        long now = clock.instant().getEpochSecond();
        claims.putIfAbsent("iat", now);
        claims.putIfAbsent("exp", now + ttl.toSeconds());

        String header = ENC.encodeToString(HEADER_JSON.getBytes(StandardCharsets.UTF_8));
        String body = ENC.encodeToString(objectMapper.writeValueAsBytes(claims));
        String signingInput = header + "." + body;
        return Optional.of(signingInput + "." + ENC.encodeToString(hmac(signingInput)));
    }

    /**
     * 서명·알고리즘·만료를 검증하고 클레임을 돌려준다. 실패하면 empty.
     * OnlyOffice가 헤더 토큰에 {@code {"payload": {...}}} 형태로 감싸 보내는 경우 안쪽을 꺼낸다.
     */
    public Optional<Map<String, Object>> verify(String token) {
        if (!enabled() || token == null || token.isBlank()) return Optional.empty();
        String[] parts = token.split("\\.", -1);
        if (parts.length != 3) return Optional.empty();
        try {
            Map<String, Object> header = readMap(DEC.decode(parts[0]));
            if (!"HS256".equals(header.get("alg"))) return Optional.empty();

            byte[] expected = hmac(parts[0] + "." + parts[1]);
            if (!MessageDigest.isEqual(expected, DEC.decode(parts[2]))) return Optional.empty();

            Map<String, Object> claims = readMap(DEC.decode(parts[1]));
            // exp 필수: 만료 없는 토큰은 유출되면 비밀키를 바꿀 때까지 계속 쓸 수 있다
            if (!(claims.get("exp") instanceof Number exp)
                    || exp.longValue() < clock.instant().getEpochSecond()) {
                return Optional.empty();
            }
            if (claims.get("payload") instanceof Map<?, ?> inner) {
                @SuppressWarnings("unchecked")
                Map<String, Object> unwrapped = (Map<String, Object>) inner;
                return Optional.of(unwrapped);
            }
            return Optional.of(claims);
        } catch (RuntimeException e) {
            log.debug("OnlyOffice JWT 검증 실패: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /** "Bearer xxx" → "xxx" */
    public static String bearer(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith("Bearer ")) return null;
        return authorizationHeader.substring("Bearer ".length()).trim();
    }

    private Map<String, Object> readMap(byte[] json) {
        return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
    }

    private byte[] hmac(String input) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return mac.doFinal(input.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC 계산 실패", e);
        }
    }
}
