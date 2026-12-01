package com.example.projtrack.project.member;

import com.example.projtrack.project.member.MemberDtos.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Member", description = "사업 참여자 관리 (관리: 활성 PM 또는 PMO)")
@RestController
@RequiredArgsConstructor
public class ProjectMemberController {

    private final ProjectMemberService service;

    @Operation(operationId = "listMembers", summary = "참여자 목록 (활성·종료 포함)")
    @GetMapping("/api/v1/projects/{projectId}/members")
    public List<MemberResponse> list(@PathVariable Long projectId) {
        return service.list(projectId);
    }

    @Operation(operationId = "addMember", summary = "참여자 추가 (사유 선택)")
    @PostMapping("/api/v1/projects/{projectId}/members")
    @ResponseStatus(HttpStatus.CREATED)
    public MemberResponse add(@PathVariable Long projectId, @RequestBody @Valid AddMemberRequest req) {
        return service.add(projectId, req.userId(), req.role(), req.joinedAt(), req.reason());
    }

    @Operation(operationId = "updateMember", summary = "참여자 역할 변경·이탈일 지정 (사유 필수)")
    @PatchMapping("/api/v1/projects/{projectId}/members/{memberId}")
    public MemberResponse update(@PathVariable Long projectId, @PathVariable Long memberId,
                                 @RequestBody @Valid UpdateMemberRequest req) {
        return service.update(projectId, memberId, req.role(), req.leftAt(), req.reason());
    }

    @Operation(operationId = "searchUsers", summary = "사용자 검색 (활성 PM 또는 PMO, 재직자만, 최대 20건)")
    @GetMapping("/api/v1/users")
    public List<UserSummary> searchUsers(@RequestParam(required = false) String q) {
        return service.searchUsers(q);
    }
}
