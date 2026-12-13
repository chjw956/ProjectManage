package com.example.projtrack.common;

import jakarta.persistence.EntityNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;
import java.util.NoSuchElementException;

/**
 * 전역 예외 처리기.
 * RFC 7807 ProblemDetail 형식으로 응답한다 (spring.mvc.problemdetails.enabled=true).
 *
 * <p>서비스의 ProjectAccessChecker가 던지는 AccessDeniedException은 컨트롤러 예외로 전파되므로
 * 여기서 403으로 바꾼다. (없으면 아래 Exception 핸들러가 잡아 500이 된다.)
 * 인증 실패(401)는 SecurityFilterChain에서 처리된다.</p>
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler({EntityNotFoundException.class, NoSuchElementException.class})
    ProblemDetail handleNotFound(RuntimeException ex, HttpServletRequest request) {
        log.info("404 {} {}: {}", request.getMethod(), request.getRequestURI(), ex.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail handleForbidden(AccessDeniedException ex, HttpServletRequest request) {
        // 거부 시도는 매번 WARN (사용자·요청 ID는 로그 패턴의 MDC). 감사 로그 DENIED는 ProjectAccessChecker가 남긴다
        log.warn("403 {} {}: {}", request.getMethod(), request.getRequestURI(), ex.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, ex.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail handleBadRequest(IllegalArgumentException ex, HttpServletRequest request) {
        log.info("400 {} {}: {}", request.getMethod(), request.getRequestURI(), ex.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        log.info("400 {} {}: 입력값 검증 실패 {}", request.getMethod(), request.getRequestURI(),
            ex.getBindingResult().getFieldErrors().stream().map(e -> e.getField()).toList());
        ProblemDetail pd = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        pd.setDetail("입력값이 올바르지 않습니다.");
        pd.setProperty("errors", ex.getBindingResult().getFieldErrors().stream()
            .map(e -> Map.of("field", e.getField(), "message", e.getDefaultMessage()))
            .toList());
        return pd;
    }

    @ExceptionHandler(com.example.projtrack.auth.login.LoginException.class)
    ProblemDetail handleLogin(com.example.projtrack.auth.login.LoginException ex) {
        // 기록은 LoginService가 남긴다 (감사 로그·WARN)
        return ProblemDetail.forStatusAndDetail(ex.status(), ex.getMessage());
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail handleGeneral(Exception ex, HttpServletRequest request) {
        // 스프링이 만든 요청 오류(파라미터 형식·누락, 본문 읽기 실패, 지원하지 않는 메서드 등)는 그 상태 그대로 돌려주고
        // 스택 없이 INFO로 남긴다 (logging-review.md L-B). 그 외만 500 + ERROR
        if (ex instanceof ErrorResponse er && er.getStatusCode().is4xxClientError()) {
            log.info("{} {} {}: {}", er.getStatusCode().value(), request.getMethod(), request.getRequestURI(), ex.getMessage());
            return er.getBody();
        }
        log.error("Unhandled exception at {} {}", request.getMethod(), request.getRequestURI(), ex);
        return ProblemDetail.forStatusAndDetail(
            HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다.");
    }
}
