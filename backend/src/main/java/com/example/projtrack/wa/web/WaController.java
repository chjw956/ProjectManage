package com.example.projtrack.wa.web;

import com.example.projtrack.wa.card.WaCardService;
import com.example.projtrack.wa.draft.WaDraftService;
import com.example.projtrack.wa.txn.WaTxnService;
import com.example.projtrack.wa.web.WaDtos.WaDraftCancelRequest;
import com.example.projtrack.wa.web.WaDtos.WaDraftCreateRequest;
import com.example.projtrack.wa.web.WaDtos.WaDraftDecisionRequest;
import com.example.projtrack.wa.web.WaDtos.WaDraftPreviewRequest;
import com.example.projtrack.wa.web.WaDtos.WaDraftPreviewResponse;
import com.example.projtrack.wa.web.WaDtos.WaDraftResponse;
import com.example.projtrack.wa.web.WaDtos.WaDraftSendInfo;
import com.example.projtrack.wa.web.WaDtos.WaDraftSentRequest;
import com.example.projtrack.wa.web.WaDtos.WaCardRequest;
import com.example.projtrack.wa.web.WaDtos.WaCardResponse;
import com.example.projtrack.wa.web.WaDtos.WaCardUpdateRequest;
import com.example.projtrack.wa.web.WaDtos.WaStatusResponse;
import com.example.projtrack.wa.web.WaDtos.WaSyncResult;
import com.example.projtrack.wa.web.WaDtos.WaMatchRequest;
import com.example.projtrack.wa.web.WaDtos.WaTxnListResponse;
import com.example.projtrack.wa.web.WaDtos.WaTxnResponse;
import com.example.projtrack.wa.web.WaDtos.WaUnmatchRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** WA 법인카드 연동 — 수집(WA-a)·매칭(WA-b)·증적 기안(WA-c1) (docs/plans/slice-wa.md) */
@Tag(name = "WA")
@RestController
@RequestMapping("/api/v1/projects/{projectId}/wa")
@RequiredArgsConstructor
public class WaController {

    private final WaCardService cards;
    private final WaTxnService txns;
    private final WaDraftService drafts;

    @Operation(operationId = "waStatus", summary = "법인카드 연동 현황 (켜짐·버튼 표시·카드 수·마지막 수집)")
    @GetMapping("/status")
    public WaStatusResponse status(@PathVariable Long projectId) {
        return txns.status(projectId);
    }

    @Operation(operationId = "listWaCards", summary = "사업 법인카드 목록")
    @GetMapping("/cards")
    public List<WaCardResponse> cards(@PathVariable Long projectId) {
        return cards.list(projectId);
    }

    @Operation(operationId = "registerWaCard", summary = "법인카드 등록 (활성 PM)")
    @PostMapping("/cards")
    @ResponseStatus(HttpStatus.CREATED)
    public WaCardResponse register(@PathVariable Long projectId, @RequestBody WaCardRequest req) {
        return cards.register(projectId, req);
    }

    @Operation(operationId = "updateWaCard", summary = "법인카드 별칭·해제·다시 사용 (활성 PM, 해제는 사유 필수)")
    @PatchMapping("/cards/{cardId}")
    public WaCardResponse update(@PathVariable Long projectId, @PathVariable Long cardId, @RequestBody WaCardUpdateRequest req) {
        return cards.update(projectId, cardId, req);
    }

    @Operation(operationId = "listWaTransactions",
        summary = "법인카드 거래 (이 사업에 매칭된 거래 + 미매칭: 활성 PM은 사업 카드 전체, 카드 소지자는 자기 카드)")
    @GetMapping("/transactions")
    public WaTxnListResponse transactions(@PathVariable Long projectId,
                                        @RequestParam(required = false) String status,
                                        @RequestParam(required = false) Long cardId,
                                        @RequestParam(required = false) String match) {
        return txns.list(projectId, status, cardId, match);
    }

    @Operation(operationId = "matchWaTransaction", summary = "거래를 이 사업(정부사업은 비목)에 연결하고 적요·세목 저장")
    @PutMapping("/transactions/{txnId}")
    public WaTxnResponse match(@PathVariable Long projectId, @PathVariable Long txnId, @RequestBody WaMatchRequest req) {
        return txns.match(projectId, txnId, req);
    }

    @Operation(operationId = "unmatchWaTransaction", summary = "거래 연결 해제 (집행 항목이 있으면 사유 필수, 집행 항목 삭제)")
    @DeleteMapping("/transactions/{txnId}/match")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unmatch(@PathVariable Long projectId, @PathVariable Long txnId,
                        @RequestBody(required = false) WaUnmatchRequest req) {
        txns.unmatch(projectId, txnId, req == null ? null : req.reason());
    }

    @Operation(operationId = "syncWa", summary = "지금 가져오기 (활성 PM·카드 소지자)")
    @PostMapping("/sync")
    public WaSyncResult sync(@PathVariable Long projectId) {
        return txns.syncNow(projectId);
    }

    // ------------------------------------------------------------------ 증적 기안 (WA-c1, §F-5)

    @Operation(operationId = "listWaDrafts", summary = "증적 기안 목록 (최신순, 최대 100건)")
    @GetMapping("/drafts")
    public List<WaDraftResponse> drafts(@PathVariable Long projectId) {
        return drafts.list(projectId);
    }

    @Operation(operationId = "previewWaDraft", summary = "증적 기안 본문 미리보기 (활성 PM, 저장·바깥 호출 없음)")
    @PostMapping("/drafts/preview")
    public WaDraftPreviewResponse preview(@PathVariable Long projectId, @RequestBody WaDraftPreviewRequest req) {
        return drafts.preview(projectId, req.txnIds());
    }

    @Operation(operationId = "createWaDraft",
        summary = "증적 기안 예약 (활성 PM). 거래를 잠그고 브라우저가 그룹웨어 기안 API로 보낼 값을 돌려준다. 미리보기와 본문이 다르면 409")
    @PostMapping("/drafts")
    @ResponseStatus(HttpStatus.CREATED)
    public WaDraftSendInfo create(@PathVariable Long projectId, @RequestBody WaDraftCreateRequest req) {
        return drafts.create(projectId, req.txnIds(), req.previewHash());
    }

    @Operation(operationId = "getWaDraftSendInfo", summary = "기안 본문·보낼 값 (다시 보내기·HTML 복사, 활성 PM)")
    @GetMapping("/drafts/{draftId}/html")
    public WaDraftSendInfo html(@PathVariable Long projectId, @PathVariable Long draftId) {
        return drafts.sendInfo(projectId, draftId);
    }

    @Operation(operationId = "markWaDraftSent", summary = "기안이 올라감 (API·MANUAL, 문서 번호 선택). 올라간 기안에는 빈 문서 번호만 채운다")
    @PostMapping("/drafts/{draftId}/sent")
    public WaDraftResponse sent(@PathVariable Long projectId, @PathVariable Long draftId, @RequestBody WaDraftSentRequest req) {
        return drafts.sent(projectId, draftId, req.via(), req.docNo());
    }

    @Operation(operationId = "cancelWaDraft", summary = "올라가지 않은 기안 취소 (사유 필수, 거래 잠금 해제)")
    @PostMapping("/drafts/{draftId}/cancel")
    public WaDraftResponse cancel(@PathVariable Long projectId, @PathVariable Long draftId, @RequestBody WaDraftCancelRequest req) {
        return drafts.cancel(projectId, draftId, req.reason());
    }

    @Operation(operationId = "decideWaDraft", summary = "결재 결과 표시: APPROVED / REJECTED(사유 필수, 거래 잠금 해제)")
    @PostMapping("/drafts/{draftId}/decision")
    public WaDraftResponse decide(@PathVariable Long projectId, @PathVariable Long draftId, @RequestBody WaDraftDecisionRequest req) {
        return drafts.decide(projectId, draftId, req.decision(), req.reason());
    }
}
