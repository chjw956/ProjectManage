package com.example.projtrack.wa.web;

import com.example.projtrack.wa.card.WaCardService;
import com.example.projtrack.wa.txn.WaTxnService;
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

/** WA 법인카드 연동 — 수집(WA-a)·매칭(WA-b) (docs/plans/slice-wa.md) */
@Tag(name = "WA")
@RestController
@RequestMapping("/api/v1/projects/{projectId}/wa")
@RequiredArgsConstructor
public class WaController {

    private final WaCardService cards;
    private final WaTxnService txns;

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
}
