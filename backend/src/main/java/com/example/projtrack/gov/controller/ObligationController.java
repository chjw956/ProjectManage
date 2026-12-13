package com.example.projtrack.gov.controller;

import com.example.projtrack.budget.dto.BudgetDtos;
import com.example.projtrack.gov.ObligationService;
import com.example.projtrack.gov.dto.ObligationDtos;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@Tag(name = "Obligation", description = "정부사업 의무 일정 (보고·정산·성과 보고)")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ObligationController {

    private final ObligationService obligationService;

    @Operation(operationId = "listObligations", summary = "사업의 의무 일정 (기한순, 정부사업이 아니면 404)")
    @GetMapping("/projects/{projectId}/obligations")
    public ObligationDtos.ListResponse list(@PathVariable Long projectId) {
        return obligationService.list(projectId);
    }

    @Operation(operationId = "getObligationCalendar",
        summary = "전체 의무 일정 캘린더 (내가 조회할 수 있는 정부사업만, 기간 400일 이내)")
    @GetMapping("/obligations")
    public List<ObligationDtos.Item> calendar(
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return obligationService.calendar(from, to);
    }

    @Operation(operationId = "createObligation", summary = "의무 일정 등록 (활성 PM, 협약이 있어야 함)")
    @PostMapping("/projects/{projectId}/obligations")
    @ResponseStatus(HttpStatus.CREATED)
    public ObligationDtos.Item create(@PathVariable Long projectId, @RequestBody @Valid ObligationDtos.Request req) {
        return obligationService.create(projectId, req);
    }

    @Operation(operationId = "updateObligation", summary = "의무 일정 수정 (활성 PM, 기한 변경은 사유 필수)")
    @PutMapping("/projects/{projectId}/obligations/{obligationId}")
    public ObligationDtos.Item update(@PathVariable Long projectId, @PathVariable Long obligationId,
                                      @RequestBody @Valid ObligationDtos.Request req) {
        return obligationService.update(projectId, obligationId, req);
    }

    @Operation(operationId = "completeObligation", summary = "완료 처리 (활성 PM, 완료일 미지정이면 오늘)")
    @PostMapping("/projects/{projectId}/obligations/{obligationId}/complete")
    public ObligationDtos.Item complete(@PathVariable Long projectId, @PathVariable Long obligationId,
                                        @RequestBody(required = false) @Valid ObligationDtos.CompleteRequest req) {
        return obligationService.complete(projectId, obligationId, req);
    }

    @Operation(operationId = "reopenObligation", summary = "완료 취소 (활성 PM, 사유 필수)")
    @PostMapping("/projects/{projectId}/obligations/{obligationId}/reopen")
    public ObligationDtos.Item reopen(@PathVariable Long projectId, @PathVariable Long obligationId,
                                      @RequestBody @Valid ObligationDtos.ReopenRequest req) {
        return obligationService.reopen(projectId, obligationId, req.reason());
    }

    @Operation(operationId = "deleteObligation", summary = "의무 일정 삭제 (활성 PM, 사유 필수)")
    @DeleteMapping("/projects/{projectId}/obligations/{obligationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long projectId, @PathVariable Long obligationId,
                       @RequestBody @Valid BudgetDtos.DeleteRequest req) {
        obligationService.delete(projectId, obligationId, req.reason());
    }
}
