package com.example.projtrack.auth.login;

import com.example.projtrack.auth.audit.AuditRecorder;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.repository.AppUserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 로그인·로그아웃 (pilot-auth-deploy.md A-1~A-3, 결정 PD-2·PD-4·PD-5).
 * <ul>
 *   <li>디렉터리(AD)로 비밀번호를 확인하고, 동기화된 app_user(재직 중)와 이어 세션을 만든다</li>
 *   <li>실패 문구는 둘뿐: 비밀번호·잠금은 같은 문구(401), AD는 맞지만 쓸 수 없는 계정은 403</li>
 *   <li>감사 로그: LOGIN, LOGIN_FAILED(계정 이름·사유), LOGOUT, 쓸 수 없는 계정은 DENIED. 비밀번호는 어디에도 남기지 않는다</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoginService {

    static final String BAD_LOGIN = "아이디 또는 비밀번호가 맞지 않습니다.";
    static final String NOT_ALLOWED = "사용 권한이 없는 계정입니다.";

    private final LoginConfig.LoginDirectory directory;
    private final LoginThrottle throttle;
    private final AuthProperties props;
    private final AppUserRepository userRepo;
    private final AuditRecorder auditRecorder;
    private final SecurityContextRepository contextRepository;
    private final Clock clock;

    public String mode() {
        return directory.authenticator() == null ? "none" : "form";
    }

    public void login(String rawUsername, String password, HttpServletRequest req, HttpServletResponse res) {
        if (directory.authenticator() == null) {
            throw new LoginException(HttpStatus.SERVICE_UNAVAILABLE, "로그인 방식이 설정되지 않았습니다. 시스템 관리자에게 문의하세요.");
        }
        String username = normalize(rawUsername);
        var now = clock.instant();
        if (throttle.isLocked(username, now)) {
            failed(username, "LOCKED", req);
            throw new LoginException(HttpStatus.UNAUTHORIZED, BAD_LOGIN);
        }

        DirectoryAuthenticator.Result result;
        try {
            result = directory.authenticator().authenticate(username, password);
        } catch (DirectoryAuthenticator.DirectoryUnavailableException e) {
            log.warn("로그인: 인증 서버 연결 실패 ({})", e.getMessage());
            throw new LoginException(HttpStatus.SERVICE_UNAVAILABLE, "인증 서버에 연결할 수 없습니다. 잠시 뒤 다시 시도하세요.");
        }
        if (!result.ok()) {
            throttle.recordFailure(username, now);
            failed(username, result.outcome().name(), req);
            throw new LoginException(HttpStatus.UNAUTHORIZED, BAD_LOGIN);
        }
        throttle.recordSuccess(username);

        Optional<AppUser> user = "emp-no".equals(props.match())
            ? Optional.ofNullable(result.employeeId()).flatMap(userRepo::findByEmpNo)
            : userRepo.findByUsernameIgnoreCase(result.account());
        if (user.isEmpty() || !"ACTIVE".equals(user.get().getEmploymentStatus())) {
            auditRecorder.denied(user.map(AppUser::getUserId).orElse(null),
                user.map(AppUser::getUsername).orElse(result.account()), null, "ACTIVE_USER");
            log.warn("로그인 거부: 미등록 또는 재직 아님 (account={})", result.account());
            throw new AccessDeniedException(NOT_ALLOWED);
        }

        AppUser u = user.get();
        // 세션 고정 방지: 이전 세션을 버리고 새로 만든다
        var old = req.getSession(false);
        if (old != null) old.invalidate();
        req.getSession(true);
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
            u.getUsername(), null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, req, res);

        auditRecorder.event(u.getUserId(), u.getUsername(), "LOGIN", null, Map.of("ip", ip(req)));
        log.info("로그인: {}", u.getUsername());
    }

    public void logout(HttpServletRequest req, HttpServletResponse res) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getName() != null) {
            var user = userRepo.findByUsername(auth.getName());
            auditRecorder.event(user.map(AppUser::getUserId).orElse(null), auth.getName(), "LOGOUT", null, null);
            log.info("로그아웃: {}", auth.getName());
        }
        new SecurityContextLogoutHandler().logout(req, res, auth);
    }

    private void failed(String username, String reason, HttpServletRequest req) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("reason", reason);
        detail.put("ip", ip(req));
        auditRecorder.event(null, username.isEmpty() ? "(빈 계정)" : username, "LOGIN_FAILED", null, detail);
        log.warn("로그인 실패: account={}, reason={}", username, reason);
    }

    /** 앞뒤 공백, DOMAIN\계정, 계정@도메인을 계정만으로. 100자로 자르고 제어 문자는 뺀다 */
    static String normalize(String raw) {
        if (raw == null) return "";
        String s = raw.strip();
        int slash = s.lastIndexOf('\\');
        if (slash >= 0) s = s.substring(slash + 1);
        int at = s.indexOf('@');
        if (at > 0) s = s.substring(0, at);
        s = s.replaceAll("\\p{Cntrl}", "");
        return s.length() > 100 ? s.substring(0, 100) : s;
    }

    private static String ip(HttpServletRequest req) {
        String ip = req.getRemoteAddr();
        return ip == null ? "" : ip;
    }
}
