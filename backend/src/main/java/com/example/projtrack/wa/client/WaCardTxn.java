package com.example.projtrack.wa.client;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * WA 카드 사용 거래 한 건 (가정 A-2). 클라이언트가 WA 응답을 이 형태로 바꿔 넘긴다.
 * 카드 전체 번호는 담지 않는다 — 받자마자 뒤 4자리만 남긴다 (A-3).
 *
 * @param waKey       WA 거래 고유 ID (없으면 null → 수집 쪽에서 해시 키, C-4)
 * @param last4       카드번호 뒤 4자리
 * @param holderEmpNo 카드 소지자 사번 (응답에 없으면 null)
 * @param holderName  카드 소지자 이름
 * @param usedAt      사용 일시
 * @param merchant    가맹점
 * @param amount      금액 (원)
 * @param statusCode  WA 결재 상태 원래 코드 (wa.status-mapping으로 바꾼다)
 * @param docNo       원 결재 문서 번호
 */
public record WaCardTxn(
    String waKey,
    String last4,
    String holderEmpNo,
    String holderName,
    OffsetDateTime usedAt,
    String merchant,
    BigDecimal amount,
    String statusCode,
    String docNo
) {

    @Override
    public String toString() {
        // 로그에 금액·가맹점이 실수로 남지 않게 (slice-wa.md §H-3)
        return "WaCardTxn[last4=" + last4 + "]";
    }
}
