package com.example.projtrack.wa.client;

/** WA 호출 실패 (연결·시간 초과·응답 형식). 메시지에 금액·카드 전체 번호·토큰을 넣지 않는다. */
public class WaClientException extends RuntimeException {

    public WaClientException(String message) {
        super(message);
    }

    public WaClientException(String message, Throwable cause) {
        super(message, cause);
    }
}
