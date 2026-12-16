package com.example.projtrack.docqa.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * 증적 챗봇을 쓸 수 없음. ProblemDetail에 {@code reason}을 넣는다.
 * <ul>
 *   <li>{@code SECRET} 403: 기밀 사업은 색인·챗봇 모두 없음 (Q-4). 권한 거부가 아니라 감사 로그 DENIED를 남기지 않는다</li>
 *   <li>{@code OFF} 409: 색인이 꺼져 있음 (`docqa.enabled`, 결정 T-1)</li>
 *   <li>{@code RATE_LIMIT} 429: 분당 질문 수 초과</li>
 * </ul>
 */
public class DocQaUnavailableException extends ErrorResponseException {

    public DocQaUnavailableException(HttpStatus status, String reason, String detail) {
        super(status, problem(status, reason, detail), null);
    }

    private static ProblemDetail problem(HttpStatus status, String reason, String detail) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setProperty("reason", reason);
        return pd;
    }

    public static DocQaUnavailableException secret() {
        return new DocQaUnavailableException(HttpStatus.FORBIDDEN, "SECRET", "기밀 사업에서는 증적 챗봇을 쓸 수 없습니다.");
    }

    public static DocQaUnavailableException off() {
        return new DocQaUnavailableException(HttpStatus.CONFLICT, "OFF", "증적 챗봇이 꺼져 있습니다.");
    }

    public static DocQaUnavailableException rateLimited() {
        return new DocQaUnavailableException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMIT",
            "질문이 너무 많습니다. 1분 뒤 다시 물어봐 주세요.");
    }
}
