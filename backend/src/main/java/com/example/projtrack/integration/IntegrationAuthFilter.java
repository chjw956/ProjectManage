package com.example.projtrack.integration;

import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.repository.AppUserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 연동 API 인증 (slice-integration.md §A, 결정 I-2). {@code SecurityConfig.integrationSecurity}에서만 만든다.
 *
 * <ol>
 *   <li>{@code Authorization: Bearer <토큰>} → SHA-256을 설정의 클라이언트 해시와 상수 시간 비교 (없거나 틀리면 401)</li>
 *   <li>{@code X-Integration-User} 필수 (없으면 400) → 로컬 {@code app_user}에서 찾고 재직 중이어야 한다 (403)</li>
 *   <li>요청 종류별 scope: GET = read, {@code /events/} = write-events, {@code /weekly} 쓰기 = write-weekly (403)</li>
 *   <li>통과하면 <b>요청 사용자</b>로 인증한다. 이후 권한 판정은 일반 API와 같다 (응답은 그 사람이 볼 수 있는 것만)</li>
 * </ol>
 * 실패는 모두 WARN 로그(클라이언트·사용자·경로, 토큰은 남기지 않음)로 남긴다.
 */
@Slf4j
public class IntegrationAuthFilter extends OncePerRequestFilter {

    public static final String USER_HEADER = "X-Integration-User";
    /** 요청 속성: 통과한 클라이언트 ID (감사 로그 detail.via) */
    public static final String CLIENT_ATTR = "projtrack.integration.client";
    private static final Pattern VALID_USER = Pattern.compile("[A-Za-z0-9._-]{1,100}");

    private final IntegrationProperties props;
    private final AppUserRepository userRepo;

    public IntegrationAuthFilter(IntegrationProperties props, AppUserRepository userRepo) {
        this.props = props;
        this.userRepo = userRepo;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String path = req.getRequestURI().substring(req.getContextPath().length());
        String auth = req.getHeader("Authorization");
        Optional<IntegrationProperties.Client> client = auth != null && auth.startsWith("Bearer ")
            ? match(auth.substring(7).strip()) : Optional.empty();
        if (client.isEmpty()) {
            log.warn("연동 인증 실패: 토큰 {} ({} {})", auth == null ? "없음" : "불일치", req.getMethod(), path);
            res.setHeader("WWW-Authenticate", "Bearer");
            problem(res, HttpStatus.UNAUTHORIZED, "연동 토큰이 없거나 올바르지 않습니다.");
            return;
        }
        String clientId = client.get().id();
        String username = req.getHeader(USER_HEADER);
        if (username == null || !VALID_USER.matcher(username).matches()) {
            log.warn("연동 요청 거부: 요청 사용자 헤더 없음 (client={}, {} {})", clientId, req.getMethod(), path);
            problem(res, HttpStatus.BAD_REQUEST, USER_HEADER + " 헤더에 요청 사용자 계정을 넣어야 합니다.");
            return;
        }
        Optional<AppUser> user = userRepo.findByUsername(username);
        if (user.isEmpty() || !"ACTIVE".equals(user.get().getEmploymentStatus())) {
            log.warn("연동 요청 거부: 사용자 {} (client={}, user={}, {} {})",
                user.isEmpty() ? "없음" : "재직 아님", clientId, username, req.getMethod(), path);
            problem(res, HttpStatus.FORBIDDEN, "요청 사용자가 없거나 재직 중이 아닙니다.");
            return;
        }
        String scope = requiredScope(req.getMethod(), path);
        if (scope == null || !client.get().scopes().contains(scope)) {
            log.warn("연동 요청 거부: scope 없음 (client={}, user={}, 필요={}, {} {})",
                clientId, username, scope, req.getMethod(), path);
            problem(res, HttpStatus.FORBIDDEN, "이 연동 클라이언트에 허용되지 않은 요청입니다.");
            return;
        }
        req.setAttribute(CLIENT_ATTR, clientId);
        var token = UsernamePasswordAuthenticationToken.authenticated(username, null,
            List.of(new SimpleGrantedAuthority("ROLE_INTEGRATION")));
        token.setDetails(clientId);
        SecurityContextHolder.getContext().setAuthentication(token);
        try {
            chain.doFilter(req, res);
        } finally {
            log.info("연동 호출: client={} user={} {} {} → {}", clientId, username, req.getMethod(), path, res.getStatus());
            SecurityContextHolder.clearContext();
        }
    }

    /** GET → read, /events/ POST → write-events, /weekly PUT → write-weekly, 그 외 null(거부) */
    static String requiredScope(String method, String path) {
        if ("GET".equals(method)) return IntegrationProperties.READ;
        if ("POST".equals(method) && path.contains("/events/")) return IntegrationProperties.WRITE_EVENTS;
        if ("PUT".equals(method) && path.endsWith("/weekly")) return IntegrationProperties.WRITE_WEEKLY;
        return null;
    }

    private Optional<IntegrationProperties.Client> match(String token) {
        if (token.isEmpty()) return Optional.empty();
        byte[] hash = sha256(token);
        IntegrationProperties.Client found = null;
        for (IntegrationProperties.Client c : props.clients()) {   // 모두 비교 (상수 시간)
            if (c.tokenSha256() == null) continue;
            byte[] expected;
            try {
                expected = HexFormat.of().parseHex(c.tokenSha256().strip().toLowerCase());
            } catch (IllegalArgumentException e) {
                log.error("연동 클라이언트 {}의 token-sha256이 16진수가 아닙니다", c.id());
                continue;
            }
            if (MessageDigest.isEqual(hash, expected) && found == null) found = c;
        }
        return Optional.ofNullable(found);
    }

    static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void problem(HttpServletResponse res, HttpStatus status, String detail) throws IOException {
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        res.getWriter().write("{\"status\":" + status.value() + ",\"title\":\"" + status.getReasonPhrase()
            + "\",\"detail\":\"" + detail.replace("\"", "'") + "\"}");
    }
}
