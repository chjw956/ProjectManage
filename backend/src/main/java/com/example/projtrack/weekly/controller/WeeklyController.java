package com.example.projtrack.weekly.controller;

import com.example.projtrack.weekly.WeeklyReportService;
import com.example.projtrack.weekly.WeeklyUpdateService;
import com.example.projtrack.weekly.dto.WeeklyDtos;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Weekly", description = "주간 업데이트·주간 보고서")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class WeeklyController {

    private final WeeklyUpdateService weeklyService;
    private final WeeklyReportService reportService;

    @Operation(operationId = "getWeeklyOverview", summary = "이번 주 업데이트 + 최근 12주")
    @GetMapping("/projects/{projectId}/weekly")
    public WeeklyDtos.Overview getWeeklyOverview(@PathVariable Long projectId) {
        return weeklyService.overview(projectId);
    }

    @Operation(operationId = "submitWeekly", summary = "주간 업데이트 제출 (사업·주차당 1건, 다시 내면 수정, 타임라인 WEEKLY)")
    @PutMapping("/projects/{projectId}/weekly")
    public WeeklyDtos.Update submitWeekly(@PathVariable Long projectId, @RequestBody @Valid WeeklyDtos.Submit req) {
        return weeklyService.submit(projectId, req);
    }

    @Operation(operationId = "getWeeklyReport", summary = "팀 주간 보고서 초안 (조회 가능한 사업, 마크다운)")
    @GetMapping("/weekly-report")
    public WeeklyDtos.Report getWeeklyReport(
            @Parameter(description = "주차 (예: 2026-W49). 없으면 이번 주") @RequestParam(required = false) String week) {
        return reportService.report(week);
    }
}
