package com.example.projtrack.gov.controller;

import com.example.projtrack.budget.dto.BudgetDtos;
import com.example.projtrack.gov.GovGrantService;
import com.example.projtrack.gov.dto.GovDtos;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@Tag(name = "GovGrant", description = "정부사업 협약·비목 (정부사업만)")
@RestController
@RequestMapping("/api/v1/projects/{projectId}/grant")
@RequiredArgsConstructor
public class GovGrantController {

    private final GovGrantService grantService;

    @Operation(operationId = "getGrant", summary = "협약 정보와 비목별 예산·집행 (정부사업이 아니면 404)")
    @GetMapping
    public GovDtos.Overview getGrant(@PathVariable Long projectId) {
        return grantService.overview(projectId);
    }

    @Operation(operationId = "saveGrant", summary = "협약 저장 (활성 PM·PMO, 기간·금액 변경은 사유 필수)")
    @PutMapping
    public GovDtos.Grant saveGrant(@PathVariable Long projectId, @RequestBody @Valid GovDtos.GrantRequest req) {
        return grantService.saveGrant(projectId, req);
    }

    @Operation(operationId = "createBudgetLine", summary = "비목 등록 (활성 PM, 예산은 원 단위)")
    @PostMapping("/lines")
    @ResponseStatus(HttpStatus.CREATED)
    public GovDtos.Line createBudgetLine(@PathVariable Long projectId, @RequestBody @Valid GovDtos.LineRequest req) {
        return grantService.createLine(projectId, req);
    }

    @Operation(operationId = "updateBudgetLine", summary = "비목 수정 (활성 PM, 예산 변경은 사유 필수)")
    @PutMapping("/lines/{lineId}")
    public GovDtos.Line updateBudgetLine(@PathVariable Long projectId, @PathVariable Long lineId,
                                         @RequestBody @Valid GovDtos.LineRequest req) {
        return grantService.updateLine(projectId, lineId, req);
    }

    @Operation(operationId = "deleteBudgetLine", summary = "비목 삭제 (활성 PM, 사유 필수. 연결된 집행은 미연결로)")
    @DeleteMapping("/lines/{lineId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteBudgetLine(@PathVariable Long projectId, @PathVariable Long lineId,
                                 @RequestBody @Valid BudgetDtos.DeleteRequest req) {
        grantService.deleteLine(projectId, lineId, req.reason());
    }
}
