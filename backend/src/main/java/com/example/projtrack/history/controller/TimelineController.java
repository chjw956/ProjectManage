package com.example.projtrack.history.controller;

import com.example.projtrack.history.TimelineService;
import com.example.projtrack.history.dto.TimelineDtos;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@Tag(name = "Timeline", description = "히스토리 타임라인")
@RestController
@RequestMapping("/api/v1/projects/{projectId}/timeline")
@RequiredArgsConstructor
public class TimelineController {

    private final TimelineService timelineService;

    @Operation(operationId = "listTimeline", summary = "타임라인 (최신순, 쪽 단위 기본 50건)")
    @GetMapping
    public TimelineDtos.Page listTimeline(
            @PathVariable Long projectId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @Parameter(description = "유형 여러 개 (types=DECISION&types=ISSUE_OPENED)") @RequestParam(required = false) List<String> types,
            @Parameter(description = "요약·사유 검색어") @RequestParam(required = false) String q,
            @Parameter(description = "true면 주요 사건(중요도 2)만") @RequestParam(defaultValue = "false") boolean major,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(required = false) Integer size) {
        return timelineService.list(projectId, from, to, types, q, major, page, size);
    }
}
