package com.example.projtrack.wa;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * WA 연동을 쓸 수 없음. ProblemDetail에 {@code reason}을 넣는다.
 * <ul>
 *   <li>{@code SECRET} 403: 기밀 사업은 WA 연동 없음 (결정 C-9). 권한 거부가 아니라 감사 로그 DENIED를 남기지 않는다</li>
 *   <li>{@code OFF} 409: 연동이 꺼져 있음 ({@code wa.client=none})</li>
 *   <li>{@code WA_ERROR} 502: WA 호출 실패 (지금 가져오기)</li>
 * </ul>
 */
public class WaUnavailableException extends ErrorResponseException {

    public WaUnavailableException(HttpStatus status, String reason, String detail) {
        super(status, problem(status, reason, detail), null);
    }

    private static ProblemDetail problem(HttpStatus status, String reason, String detail) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setProperty("reason", reason);
        return pd;
    }

    public static WaUnavailableException secret() {
        return new WaUnavailableException(HttpStatus.FORBIDDEN, "SECRET", "기밀 사업에서는 법인카드 연동을 쓸 수 없습니다.");
    }

    public static WaUnavailableException off() {
        return new WaUnavailableException(HttpStatus.CONFLICT, "OFF", "법인카드(WA) 연동이 꺼져 있습니다.");
    }

    public static WaUnavailableException waError() {
        return new WaUnavailableException(HttpStatus.BAD_GATEWAY, "WA_ERROR",
            "WA에서 카드 사용 내역을 가져오지 못했습니다. 잠시 후 다시 시도하세요.");
    }
}
