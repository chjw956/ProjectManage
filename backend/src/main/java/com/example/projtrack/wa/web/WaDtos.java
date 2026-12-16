package com.example.projtrack.wa.web;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** WA 법인카드 연동 요청·응답 (docs/api.md "법인카드(WA)") */
public final class WaDtos {

    private WaDtos() {}

    /**
     * @param last4        카드번호 뒤 4자리 (숫자 4개)
     * @param holderUserId 카드 소지자 (그 사업 활성 참여자). 공용 카드면 비우고 holderName
     * @param holderName   공용 카드 소지자 표시 이름 (holderUserId가 있으면 무시)
     * @param alias        별칭 (예: 연구장비 구매용)
     */
    public record WaCardRequest(String last4, Long holderUserId, String holderName, String alias) {}

    /**
     * @param alias  별칭 (null이면 유지, 빈 문자열이면 비움)
     * @param active 사용 여부 (해제는 사유 필수)
     * @param reason 사유
     */
    public record WaCardUpdateRequest(String alias, Boolean active, String reason) {}

    public record WaCardResponse(Long cardId, String last4, Long holderUserId, String holderName, String alias,
                               boolean active, String label) {}

    /**
     * @param enabled        연동 켜짐 ({@code wa.client} ≠ none)
     * @param canManageCards 카드 등록·해제 (활성 PM, 보관 아님)
     * @param canSync        지금 가져오기 (활성 PM 또는 이 사업 활성 카드의 소지자, 보관 아님)
     * @param activeCards    활성 카드 수
     * @param lastSyncedAt   이 사업 카드 거래를 마지막으로 받은 시각
     */
    public record WaStatusResponse(boolean enabled, boolean canManageCards, boolean canSync, int activeCards,
                                 OffsetDateTime lastSyncedAt) {}

    /**
     * @param cards         조회한 카드(뒤 4자리) 수
     * @param fetched       WA가 돌려준 거래 수
     * @param created       새로 저장한 거래
     * @param updated       상태·내용이 바뀐 거래
     * @param skippedHolder 뒤 4자리는 같지만 등록 소지자가 아닌 거래 (저장 안 함)
     * @param unknownStatus 매핑에 없는 WA 상태 코드라 건너뛴 거래
     */
    public record WaSyncResult(int cards, int fetched, int created, int updated, int skippedHolder, int unknownStatus) {
        public WaSyncResult plus(WaSyncResult o) {
            return new WaSyncResult(cards + o.cards, fetched + o.fetched, created + o.created, updated + o.updated,
                skippedHolder + o.skippedHolder, unknownStatus + o.unknownStatus);
        }

        public static WaSyncResult empty() {
            return new WaSyncResult(0, 0, 0, 0, 0, 0);
        }
    }

    /**
     * @param amount       금액 (원). 금액 권한이 없고 자기 카드도 아니면 null (결정 C-13)
     * @param waStatus     PENDING 결재 전 / APPROVED 결재완료 / REJECTED 반려 / CANCELED 취소
     */
    public record WaTxnResponse(Long txnId, OffsetDateTime usedAt, String last4, Long cardId, String cardLabel,
                              String merchant, BigDecimal amount, boolean amountMasked, String waStatus, String waDocNo,
                              OffsetDateTime syncedAt) {}

    /**
     * @param items       거래 (최신순, 최대 500건)
     * @param limitedView true면 미매칭 거래를 볼 수 없는 사용자 (활성 PM·카드 소지자만 본다, §H-1)
     */
    public record WaTxnListResponse(List<WaTxnResponse> items, boolean limitedView) {}
}
