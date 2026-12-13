package com.example.projtrack.briefing;

import com.example.projtrack.briefing.dto.BriefingDtos;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** 온보딩 브리핑 F8 (slice-integration.md §C) */
@Tag(name = "Briefing")
@RestController
@RequestMapping("/api/v1/projects/{projectId}/briefing")
@RequiredArgsConstructor
public class BriefingController {

    private final BriefingService service;

    @Operation(summary = "온보딩 브리핑 (고정본이 있으면 고정본, view=live면 지금 자동본)")
    @GetMapping
    public BriefingDtos.View getBriefing(@PathVariable Long projectId, @RequestParam(defaultValue = "pinned") String view) {
        if (!"pinned".equals(view) && !"live".equals(view)) {
            throw new IllegalArgumentException("view는 pinned 또는 live입니다.");
        }
        return service.view(projectId, "live".equals(view));
    }

    @Operation(summary = "지금 브리핑을 검수본으로 고정 (활성 PM)")
    @PostMapping("/pin")
    public BriefingDtos.View pinBriefing(@PathVariable Long projectId, @RequestBody(required = false) BriefingDtos.PinRequest req) {
        return service.pin(projectId, req);
    }
}
