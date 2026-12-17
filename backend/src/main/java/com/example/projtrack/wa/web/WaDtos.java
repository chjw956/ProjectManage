package com.example.projtrack.wa.web;

import java.math.BigDecimal;
import java.time.LocalDate;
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
     * @param canDraft       증적 기안 (활성 PM, 보관 아님, 켜짐, 결정 C-12)
     * @param draftUrl       그룹웨어 기안 API 주소 (브라우저가 부른다, C-26). 없으면 HTML 복사 방식만. 기안 권한자에게만
     */
    public record WaStatusResponse(boolean enabled, boolean canManageCards, boolean canSync, int activeCards,
                                 OffsetDateTime lastSyncedAt, boolean canDraft, String draftUrl) {}

    /**
     * @param cards         조회한 카드(뒤 4자리) 수
     * @param fetched       WA가 돌려준 거래 수
     * @param created       새로 저장한 거래
     * @param updated       상태·내용이 바뀐 거래
     * @param skippedHolder 뒤 4자리는 같지만 등록 소지자가 아닌 거래 (저장 안 함)
     * @param unknownStatus 매핑에 없는 WA 상태 코드라 건너뛴 거래
     * @param skippedCurrency 원화(KRW)가 아니라 건너뛴 거래 (결정 C-17)
     */
    public record WaSyncResult(int cards, int fetched, int created, int updated, int skippedHolder, int unknownStatus,
                               int skippedCurrency) {
        public WaSyncResult plus(WaSyncResult o) {
            return new WaSyncResult(cards + o.cards, fetched + o.fetched, created + o.created, updated + o.updated,
                skippedHolder + o.skippedHolder, unknownStatus + o.unknownStatus, skippedCurrency + o.skippedCurrency);
        }

        public static WaSyncResult empty() {
            return new WaSyncResult(0, 0, 0, 0, 0, 0, 0);
        }
    }

    /**
     * @param usedOn         사용일 (WA는 날짜만 준다, 결정 C-16)
     * @param amount         금액 (원). 금액 권한이 없고 자기 카드도 아니면 null (결정 C-13)
     * @param vatAmount      부가세 (원, 금액과 같은 규칙)
     * @param waStatus       PENDING 결재 전 / APPROVED 결재완료 / REJECTED 반려 / CANCELED 취소
     * @param accountName    SAP 계정과목 (세목 입력 참고)
     * @param sapSummary     SAP 적요 (읽기 전용, 결정 C-19)
     * @param matched        이 사업에 매칭됨
     * @param budgetLineId   매칭 비목 (정부사업)
     * @param summary        적요 (플랫폼, 200자)
     * @param subItem        세목 (자유 입력 50자, 결정 C-20)
     * @param paymentId      결재완료 뒤 생긴 집행 항목
     * @param stage          계산: UNMATCHED 미매칭 / PLANNED 집행 예정 / CONFIRMED 집행 확정 / EXCLUDED 제외(반려·취소)
     * @param canEdit        이 사용자가 매칭·적요를 고칠 수 있는지 (기안이 걸리면 false, C-34)
     * @param draftId        이 거래를 잠근 증적 기안 (PENDING·DRAFTED·APPROVED)
     * @param draftStatus    그 기안의 상태
     * @param draftBlock     증적 기안에 넣을 수 없는 이유. 넣을 수 있으면 null (§F-1)
     */
    public record WaTxnResponse(Long txnId, LocalDate usedOn, String last4, Long cardId, String cardLabel,
                              String merchant, BigDecimal amount, BigDecimal vatAmount, boolean amountMasked, String waStatus,
                              String waDocNo, String accountName, String sapSummary, OffsetDateTime syncedAt,
                              boolean matched, Long budgetLineId, String budgetLineName, String summary, String subItem,
                              Long paymentId, String stage, boolean canEdit, Long draftId, String draftStatus,
                              String draftBlock) {}

    /**
     * @param items              거래 (최신순, 최대 500건). 미매칭 + 이 사업에 매칭된 것. 다른 사업에 매칭된 거래는 빠진다 (결정 C-23)
     * @param limitedView        true면 미매칭 거래 일부만 보이는 사용자 (미매칭은 활성 PM·카드 소지자만 본다, §H-1)
     * @param needsBudgetLine    정부사업: 매칭할 때 비목 필수 (결정 C-10)
     * @param budgetLines        고를 수 있는 비목 (정부사업, 협약이 없으면 빈 목록)
     * @param subItemSuggestions 이 사업에서 쓴 세목 (많이 쓴 순, 결정 C-20)
     */
    public record WaTxnListResponse(List<WaTxnResponse> items, boolean limitedView, boolean needsBudgetLine,
                                  List<WaLineOption> budgetLines, List<String> subItemSuggestions) {}

    public record WaLineOption(Long lineId, String name) {}

    /**
     * 매칭·적요·세목 저장. 이 사업으로 매칭하고 보낸 값으로 모두 바꾼다 (비운 값은 비움).
     *
     * @param budgetLineId 비목 (정부사업 필수, 사내 사업은 비워야 한다)
     * @param summary      적요 (200자)
     * @param subItem      세목 (50자)
     */
    public record WaMatchRequest(Long budgetLineId, String summary, String subItem) {}

    /** @param reason 매칭 해제 사유 (집행 항목이 있으면 필수) */
    public record WaUnmatchRequest(String reason) {}

    // ------------------------------------------------------------------ 증적 기안 (WA-c1, slice-wa.md §F-5)

    /** @param txnIds 기안에 넣을 거래 (이 사업에 연결된 결재완료 거래, 최대 50건) */
    public record WaDraftPreviewRequest(List<Long> txnIds) {}

    /**
     * @param html        올릴 본문 (값은 HTML 이스케이프됨)
     * @param previewHash 본문 SHA-256. 기안할 때 그대로 보낸다 (다르면 409)
     * @param txnCount    거래 수
     * @param warnings    확인할 점 (예: 과제번호 없음)
     */
    public record WaDraftPreviewResponse(String html, String previewHash, int txnCount, List<String> warnings) {}

    public record WaDraftCreateRequest(List<Long> txnIds, String previewHash) {}

    public record WaDraftTxnItem(Long txnId, LocalDate usedOn, String merchant, String last4) {}

    /**
     * @param status    PENDING 올렸는지 확인 전 / DRAFTED 올라감 / APPROVED 결재완료 / REJECTED 반려 / CANCELED 취소 (C-28)
     * @param sentVia   API(브라우저가 기안 API로) / MANUAL(HTML 복사해 직접)
     * @param waDraftNo 그룹웨어 기안 문서 번호 (PM 입력, C-30)
     * @param canAct    이 사용자가 올림·취소·결재 결과를 표시할 수 있는지 (활성 PM, 보관 아님)
     */
    public record WaDraftResponse(Long draftId, String status, int txnCount, List<WaDraftTxnItem> txns, String drafterName,
                                  String waDraftNo, String sentVia, OffsetDateTime createdAt, OffsetDateTime draftedAt,
                                  OffsetDateTime decidedAt, String decidedBy, String decidedReason, boolean canAct) {}

    /**
     * 브라우저가 그룹웨어 기안 API로 보낼 값 (C-26). {@code POST url} 본문 = {@code { empNo, originId, html }}.
     *
     * @param url 기안 API 주소. 없거나 이미 올라간 기안이면 null → HTML 복사 방식
     */
    public record WaDraftSendInfo(WaDraftResponse draft, String html, String empNo, String originId, String url) {}

    /**
     * @param via   API / MANUAL
     * @param docNo 기안 문서 번호 (선택, 100자). 올라간 기안에 번호만 나중에 채울 때도 쓴다
     */
    public record WaDraftSentRequest(String via, String docNo) {}

    /** @param reason 취소 사유 (필수) */
    public record WaDraftCancelRequest(String reason) {}

    /**
     * @param decision APPROVED / REJECTED
     * @param reason   반려 사유 (반려면 필수)
     */
    public record WaDraftDecisionRequest(String decision, String reason) {}
}
