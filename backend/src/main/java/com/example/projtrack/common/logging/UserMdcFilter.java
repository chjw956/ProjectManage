package com.example.projtrack.common.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.MDC;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 인증된 사용자 계정을 MDC {@code user}와 요청 속성에 넣는다 (logging-review.md L-A).
 * Spring Security 체인 <b>뒤</b>에서 돈다. 연동 API는 요청 사용자 계정이 들어간다.
 */
public class UserMdcFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean known = auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken);
        if (known) {
            String name = auth.getName();
            MDC.put(RequestLogFilter.MDC_USER, name);
            req.setAttribute(RequestLogFilter.USER_ATTR, name);
        }
        try {
            chain.doFilter(req, res);
        } finally {
            MDC.remove(RequestLogFilter.MDC_USER);
        }
    }
}
