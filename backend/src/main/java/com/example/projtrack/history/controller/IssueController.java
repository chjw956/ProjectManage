package com.example.projtrack.history.controller;

import com.example.projtrack.history.IssueService;
import com.example.projtrack.history.dto.IssueRequests;
import com.example.projtrack.history.dto.IssueResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Issue", description = "이슈·리스크 레지스터")
@RestController
@RequestMapping("/api/v1/projects/{projectId}/issues")
@RequiredArgsConstructor
public class IssueController {

    private final IssueService issueService;

    @Operation(operationId = "listIssues", summary = "이슈 목록 (open: 해결 전, closed: 해결됨, all)")
    @GetMapping
    public List<IssueResponse> listIssues(
            @PathVariable Long projectId,
            @Parameter(description = "open | closed | all") @RequestParam(defaultValue = "open") String status) {
        return issueService.list(projectId, status);
    }

    @Operation(operationId = "getIssue", summary = "이슈 상세")
    @GetMapping("/{issueId}")
    public IssueResponse getIssue(@PathVariable Long projectId, @PathVariable Long issueId) {
        return issueService.get(projectId, issueId);
    }

    @Operation(operationId = "createIssue", summary = "이슈 등록 (쓰기 권한, 타임라인 ISSUE_OPENED)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public IssueResponse createIssue(@PathVariable Long projectId, @RequestBody @Valid IssueRequests.Create req) {
        return issueService.create(projectId, req.title(), req.grade(), req.assigneeUserId(), req.assignee(),
            req.targetDate(), req.response());
    }

    @Operation(operationId = "updateIssue", summary = "이슈 수정 (담당 변경은 사유 필수, 첫 배정 제외)")
    @PutMapping("/{issueId}")
    public IssueResponse updateIssue(@PathVariable Long projectId, @PathVariable Long issueId,
                                     @RequestBody @Valid IssueRequests.Update req) {
        return issueService.update(projectId, issueId, req.title(), req.grade(), req.targetDate(),
            Boolean.TRUE.equals(req.clearTargetDate()), req.response(), req.assigneeUserId(), req.assignee(), req.reason());
    }

    @Operation(operationId = "changeIssueStatus", summary = "이슈 상태 (해결은 해결 내용 필수, 재개는 사유 필수)")
    @PatchMapping("/{issueId}/status")
    public IssueResponse changeIssueStatus(@PathVariable Long projectId, @PathVariable Long issueId,
                                           @RequestBody @Valid IssueRequests.ChangeStatus req) {
        return issueService.changeStatus(projectId, issueId, req.status(), req.resolution(), req.reason());
    }
}
