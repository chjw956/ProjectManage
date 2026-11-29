package com.example.projtrack.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.regex.Pattern;

/**
 * <b>local 프로필 전용</b> 개발 사용자 필터. {@code SecurityConfig.localSecurity}에서만 생성한다
 * (Spring 빈이 아니므로 다른 프로필의 필터 체인에는 들어가지 않는다).
 *
 * <p>기본 사용자는 {@code local.dev-user}. {@code X-Dev-User} 헤더가 있으면 그 사용자로 인증해
 * PM·참여자·팀장·비참여자·퇴사자 시점을 바꿔 확인할 수 있다.</p>
 */
public class LocalDevUserFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Dev-User";
    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9._-]{1,100}");

    private final String defaultUser;

    public LocalDevUserFilter(String defaultUser) {
        this.defaultUser = defaultUser;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String header = req.getHeader(HEADER);
        String username = (header != null && VALID.matcher(header).matches()) ? header : defaultUser;
        SecurityContextHolder.getContext().setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                username, null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
        chain.doFilter(req, res);
    }
}
