package com.example.projtrack.auth.grant;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "AccessGrant", description = "기밀 사업 열람 권한 (PMO 요청 → PM 승인)")
@RestController
@RequestMapping("/api/v1/projects/{projectId}/access-grants")
@RequiredArgsConstructor
public class AccessGrantController {

    private final AccessGrantService service;

    @Operation(operationId = "listAccessGrants", summary = "열람 권한 내역 (PM: 전체, PMO: 본인 요청)")
    @GetMapping
    public List<AccessGrantResponse> list(@PathVariable Long projectId) {
        return service.list(projectId);
    }

    @Operation(operationId = "requestAccess", summary = "기밀 사업 열람 요청 (PMO, 1~30일)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AccessGrantResponse request(@PathVariable Long projectId,
                                       @RequestBody @Valid AccessGrantRequests.Create req) {
        return service.request(projectId, req.reason(), req.days());
    }

    @Operation(operationId = "decideAccess", summary = "열람 요청 승인·거절 (사업 PM)")
    @PatchMapping("/{grantId}")
    public AccessGrantResponse decide(@PathVariable Long projectId, @PathVariable Long grantId,
                                      @RequestBody @Valid AccessGrantRequests.Decide req) {
        return service.decide(projectId, grantId, "APPROVE".equals(req.decision()), req.comment());
    }

    @Operation(operationId = "revokeAccess", summary = "열람 권한 회수 (사업 PM, 사유 필수)")
    @PostMapping("/{grantId}/revoke")
    public AccessGrantResponse revoke(@PathVariable Long projectId, @PathVariable Long grantId,
                                      @RequestBody @Valid AccessGrantRequests.Revoke req) {
        return service.revoke(projectId, grantId, req.reason());
    }
}
