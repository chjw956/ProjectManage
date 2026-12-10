package com.example.projtrack.auth.ehr;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Admin e-HR", description = "e-HR 동기화 (ADMIN 전용)")
@RestController
@RequestMapping("/api/v1/admin/ehr-sync")
@RequiredArgsConstructor
public class EhrSyncAdminController {

    private final EhrSyncAdminService service;

    @Operation(summary = "e-HR 동기화 즉시 실행",
        description = "dryRun=true면 반영하지 않고 예정 건수(생성·갱신·회수·부서 이동)만 계산한다")
    @PostMapping
    public EhrSyncRunResponse run(@RequestParam(defaultValue = "false") boolean dryRun) {
        return service.runNow(dryRun);
    }

    @Operation(summary = "최근 동기화 이력 20건")
    @GetMapping("/runs")
    public List<EhrSyncRunResponse> runs() {
        return service.recentRuns();
    }
}
