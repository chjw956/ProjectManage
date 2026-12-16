package com.example.projtrack.wa.client;

import java.time.LocalDate;
import java.util.List;

/**
 * WA(경비 처리·전자결재) 호출 (slice-wa.md §I, 결정 C-1). 설정 {@code wa.client}로 구현을 고른다:
 * {@code fake}({@link FakeWaClient}), {@code http}(명세서를 받은 뒤 WA-d). {@code none}이면 빈이 없다.
 * 적요 저장(WA-b)·기안 생성(WA-c)은 그 단계에서 더한다.
 */
public interface WaClient {

    /**
     * 카드 사용 내역 조회 (가정 A-2: 뒤 4자리 + 기간).
     *
     * @throws WaClientException WA에 연결하지 못했거나 응답이 잘못됨
     */
    List<WaCardTxn> fetchTransactions(String last4, LocalDate from, LocalDate to);
}
