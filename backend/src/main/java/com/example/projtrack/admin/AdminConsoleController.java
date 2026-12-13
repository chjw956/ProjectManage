package com.example.projtrack.admin;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@Tag(name = "Admin Console", description = "관리자 콘솔: 전체 사업(PMO), 감사 로그(SYS_ADMIN)")
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminConsoleController {

    private final AdminProjectService projectService;
    private final AuditLogQueryService auditService;

    @Operation(summary = "전체 사업 표 (PMO). archived = active(기본)·archived·all")
    @GetMapping("/projects")
    public List<AdminProjectRow> projects(@RequestParam(required = false) String q,
                                          @RequestParam(required = false) String type,
                                          @RequestParam(required = false) String archived) {
        return projectService.list(q, type, archived);
    }

    @Operation(summary = "감사 로그 조회 (SYS_ADMIN). 기간 필수·1년 이내, 최신순")
    @GetMapping("/audit-logs")
    public AuditLogPage auditLogs(
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) String actor,
        @RequestParam(required = false) String action,
        @RequestParam(required = false) Long projectId,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "50") int size) {
        return auditService.search(from, to, actor, action, projectId, page, size);
    }
}
