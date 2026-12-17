package com.example.projtrack.wa.client;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * WA(SAP e-Accounting 법인카드 전표) 카드 사용 거래 한 건. 클라이언트가 응답을 이 형태로 바꿔 넘긴다
 * (slice-wa.md §B 명세서 대조, 결정 C-15~C-18). 응답의 나머지 필드(약 100개)는 담지 않는다.
 * 카드 전체 번호는 담지 않는다 — 받자마자 뒤 4자리만 남긴다 (A-3).
 *
 * @param waKey       거래 고유 ID. SAP 응답에는 없어 실제 클라이언트는 null (가짜·테스트용)
 * @param approvalNo  카드 승인번호 (SAP {@code mserino}). 거래 키의 기준 (C-15)
 * @param last4       카드번호 뒤 4자리 (전체 번호가 와도 수집 쪽에서 자른다)
 * @param holderEmpNo 카드 사용자 사번 (SAP {@code repid}, 없으면 null)
 * @param holderName  카드 사용자 이름 (SAP {@code repnm})
 * @param usedOn      사용일 (SAP {@code cudate}, 날짜만, C-16)
 * @param merchant    가맹점 (SAP {@code name1})
 * @param amount      금액 (SAP {@code wrbtr}, C-18)
 * @param vatAmount   부가세 (SAP {@code wmwst}, 없으면 null)
 * @param currency    통화 (SAP {@code waers}, null이면 KRW. KRW만 저장, C-17)
 * @param statusCode  결재 상태 코드 (SAP {@code appst}, wa.status-mapping으로 바꾼다, C-21)
 * @param docNo       원 결재 문서 번호 (SAP {@code spno})
 * @param accountCode 계정과목 코드 (SAP {@code hkont})
 * @param accountName 계정과목 이름 (SAP {@code hkontnm})
 * @param sapSummary  SAP 적요 (SAP {@code sgtxt}, 읽기 전용 참고값, C-19)
 */
public record WaCardTxn(
    String waKey,
    String approvalNo,
    String last4,
    String holderEmpNo,
    String holderName,
    LocalDate usedOn,
    String merchant,
    BigDecimal amount,
    BigDecimal vatAmount,
    String currency,
    String statusCode,
    String docNo,
    String accountCode,
    String accountName,
    String sapSummary
) {

    /** 필수 값만 (가짜 클라이언트·테스트용). 통화 KRW, 나머지는 비움 */
    public static WaCardTxn of(String waKey, String last4, String holderEmpNo, String holderName, LocalDate usedOn,
                               String merchant, BigDecimal amount, String statusCode, String docNo) {
        return new WaCardTxn(waKey, null, last4, holderEmpNo, holderName, usedOn, merchant, amount, null, "KRW", statusCode,
            docNo, null, null, null);
    }

    public WaCardTxn withStatus(String code) {
        return new WaCardTxn(waKey, approvalNo, last4, holderEmpNo, holderName, usedOn, merchant, amount, vatAmount, currency,
            code, docNo, accountCode, accountName, sapSummary);
    }

    @Override
    public String toString() {
        // 로그에 금액·가맹점·적요가 실수로 남지 않게 (slice-wa.md §H-3)
        return "WaCardTxn[last4=" + last4 + "]";
    }
}
