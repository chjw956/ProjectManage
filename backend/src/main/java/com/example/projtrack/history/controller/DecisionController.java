package com.example.projtrack.history.controller;

import com.example.projtrack.history.DecisionService;
import com.example.projtrack.history.dto.DecisionDtos;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Decision", description = "결정 로그")
@RestController
@RequestMapping("/api/v1/projects/{projectId}/decisions")
@RequiredArgsConstructor
public class DecisionController {

    private final DecisionService decisionService;

    @Operation(operationId = "listDecisions", summary = "결정 목록 (최신순, validOnly=true면 유효만)")
    @GetMapping
    public List<DecisionDtos.Response> listDecisions(@PathVariable Long projectId,
                                                     @RequestParam(defaultValue = "false") boolean validOnly) {
        return decisionService.list(projectId, validOnly);
    }

    @Operation(operationId = "getDecision", summary = "결정 상세 (이전·후속 결정 포함)")
    @GetMapping("/{decisionId}")
    public DecisionDtos.Response getDecision(@PathVariable Long projectId, @PathVariable Long decisionId) {
        return decisionService.get(projectId, decisionId);
    }

    @Operation(operationId = "createDecision", summary = "결정 등록·변경 (활성 PM, 선택 이유 필수, 타임라인 DECISION)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DecisionDtos.Response createDecision(@PathVariable Long projectId, @RequestBody @Valid DecisionDtos.Create req) {
        return decisionService.create(projectId, req);
    }

    @Operation(operationId = "discardDecision", summary = "결정 폐기 (활성 PM, 사유 필수)")
    @PostMapping("/{decisionId}/discard")
    public DecisionDtos.Response discardDecision(@PathVariable Long projectId, @PathVariable Long decisionId,
                                                 @RequestBody @Valid DecisionDtos.Discard req) {
        return decisionService.discard(projectId, decisionId, req.reason());
    }
}
