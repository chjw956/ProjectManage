package com.example.projtrack.budget.controller;

import com.example.projtrack.budget.BudgetService;
import com.example.projtrack.budget.dto.BudgetDtos;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Budget", description = "예산 집행 현황 (기준 이벤트·집행 항목)")
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@RequiredArgsConstructor
public class BudgetController {

    private final BudgetService budgetService;

    @Operation(operationId = "getBudget",
        summary = "예산 집행 현황 (기준 이벤트·집행 항목·요약·입력 점검·월별). 필터는 요약·월별에도 적용")
    @GetMapping("/budget")
    public BudgetDtos.Overview getBudget(@PathVariable Long projectId,
                                         @RequestParam(required = false) String q,
                                         @RequestParam(required = false) String payType,
                                         @RequestParam(required = false) String executor,
                                         @RequestParam(required = false) String timing,
                                         @RequestParam(required = false) String status) {
        return budgetService.overview(projectId, new BudgetService.Filter(q, payType, executor, timing, status));
    }

    @Operation(operationId = "saveBaseEvent", summary = "기준 이벤트 저장 (활성 PM, 예정일이 바뀌면 사유 필수)")
    @PutMapping("/budget/base-event")
    public BudgetDtos.BaseEvent saveBaseEvent(@PathVariable Long projectId,
                                              @RequestBody @Valid BudgetDtos.BaseEventRequest req) {
        return budgetService.saveBaseEvent(projectId, req);
    }

    @Operation(operationId = "getPayment", summary = "집행 항목 1건")
    @GetMapping("/payments/{paymentId}")
    public BudgetDtos.Payment getPayment(@PathVariable Long projectId, @PathVariable Long paymentId) {
        return budgetService.get(projectId, paymentId);
    }

    @Operation(operationId = "createPayment", summary = "집행 항목 등록 (활성 PM, 금액은 원 단위)")
    @PostMapping("/payments")
    @ResponseStatus(HttpStatus.CREATED)
    public BudgetDtos.Payment createPayment(@PathVariable Long projectId,
                                            @RequestBody @Valid BudgetDtos.PaymentRequest req) {
        return budgetService.create(projectId, req);
    }

    @Operation(operationId = "updatePayment",
        summary = "집행 항목 수정 (활성 PM, 보낸 값으로 모두 바꿈. 계획 변경·실집행 수정·취소는 사유 필수)")
    @PutMapping("/payments/{paymentId}")
    public BudgetDtos.Payment updatePayment(@PathVariable Long projectId, @PathVariable Long paymentId,
                                            @RequestBody @Valid BudgetDtos.PaymentRequest req) {
        return budgetService.update(projectId, paymentId, req);
    }

    @Operation(operationId = "deletePayment", summary = "집행 항목 삭제 (활성 PM, 사유 필수)")
    @DeleteMapping("/payments/{paymentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePayment(@PathVariable Long projectId, @PathVariable Long paymentId,
                              @RequestBody @Valid BudgetDtos.DeleteRequest req) {
        budgetService.delete(projectId, paymentId, req.reason());
    }
}
