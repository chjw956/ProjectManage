package com.example.projtrack.auth.login;

import org.springframework.http.HttpStatus;

/** 로그인 실패 응답 (401 비밀번호·잠금, 503 디렉터리 연결 불가·로그인 미설정). 메시지는 화면에 그대로 보인다 */
public class LoginException extends RuntimeException {

    private final HttpStatus status;

    public LoginException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
