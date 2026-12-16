package com.example.projtrack.wa.card;

import java.util.Set;

/**
 * 거래가 등록 카드의 것인지 판정 (순수 함수, slice-wa.md §D-1, 결정 C-2·C-3).
 * 뒤 4자리만으로는 다른 사람 카드와 겹칠 수 있어 소지자 사번까지 맞춰 본다.
 */
public final class CardMatch {

    private CardMatch() {}

    /**
     * @param cardLast4        등록 카드 뒤 4자리
     * @param cardHolderUserId 등록 카드 소지자 (공용 카드면 null)
     * @param holderEmpNos     소지자의 사번들 (본사·자회사 겸직이면 여러 개)
     * @param txnLast4         거래 뒤 4자리
     * @param txnEmpNo         거래 소지자 사번 (WA 응답에 없으면 null)
     * @param holderInResponse WA 응답에 소지자가 오는지 (가정 A-2)
     */
    public static boolean belongs(String cardLast4, Long cardHolderUserId, Set<String> holderEmpNos,
                                  String txnLast4, String txnEmpNo, boolean holderInResponse) {
        if (cardLast4 == null || !cardLast4.equals(txnLast4)) return false;
        // 공용 카드, 소지자를 알 수 없는 응답: 뒤 4자리로만 (C-3: 이때는 사업 안에서 같은 뒤 4자리를 한 장만 등록한다)
        if (cardHolderUserId == null || !holderInResponse || txnEmpNo == null || txnEmpNo.isBlank()) return true;
        return holderEmpNos != null && holderEmpNos.contains(txnEmpNo.strip());
    }
}
