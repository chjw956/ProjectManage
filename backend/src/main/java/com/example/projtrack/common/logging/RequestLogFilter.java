package com.example.projtrack.common.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 요청 로그 (docs/plans/logging-review.md L-A, 결정 L-2). Spring Security보다 먼저 돈다.
 *
 * <ul>
 *   <li>요청 ID: 들어온 {@code X-Request-Id}가 안전한 형식이면 이어 쓰고, 아니면 새로 만든다.
 *       MDC {@code reqId}와 응답 헤더에 넣어 한 요청의 로그 줄을 묶는다</li>
 *   <li>끝나면 INFO 한 줄: 사용자·메서드·경로·상태·소요 ms. <b>쿼리 문자열·본문·헤더 값은 남기지 않는다</b>
 *       (금액·개인정보·토큰 유출 방지)</li>
 *   <li>사용자는 {@link UserMdcFilter}가 인증 뒤 요청 속성에 넣은 값을 읽는다</li>
 * </ul>
 */
public class RequestLogFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-Id";
    public static final String MDC_REQ = "reqId";
    public static final String MDC_USER = "user";
    static final String USER_ATTR = "projtrack.log.user";

    private static final Logger log = LoggerFactory.getLogger("projtrack.request");
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9-]{8,64}");

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = path(request);
        return path.startsWith("/actuator/health") || path.startsWith("/v3/api-docs")
            || path.startsWith("/swagger-ui") || path.equals("/favicon.ico");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String incoming = req.getHeader(HEADER);
        String reqId = incoming != null && SAFE_ID.matcher(incoming).matches()
            ? incoming : UUID.randomUUID().toString().substring(0, 13);
        MDC.put(MDC_REQ, reqId);
        res.setHeader(HEADER, reqId);
        long start = System.nanoTime();
        try {
            chain.doFilter(req, res);
        } finally {
            long ms = (System.nanoTime() - start) / 1_000_000;
            Object user = req.getAttribute(USER_ATTR);
            if (user != null) MDC.put(MDC_USER, user.toString());
            log.info("{} {} → {} {}ms", req.getMethod(), path(req), res.getStatus(), ms);
            MDC.remove(MDC_USER);
            MDC.remove(MDC_REQ);
        }
    }

    static String path(HttpServletRequest req) {
        String uri = req.getRequestURI();
        String path = uri.substring(req.getContextPath().length());
        return path.length() > 300 ? path.substring(0, 300) : path;
    }
}
