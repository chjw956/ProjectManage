package com.example.projtrack.history.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.time.LocalDate;

/** 이슈 등록·수정·상태 변경 요청 (slice-collab-work §D) */
public final class IssueRequests {

    private IssueRequests() {}

    /** 담당자: assigneeUserId(사업 활성 참여자) 또는 외부 인력 이름 assignee */
    @Schema(name = "IssueCreateRequest")
    public record Create(
        @NotBlank String title,
        @NotBlank @Pattern(regexp = "HIGH|MID|LOW") String grade,
        Long assigneeUserId,
        String assignee,
        LocalDate targetDate,
        String response
    ) {}

    /** null이면 유지. 담당 변경·해제는 reason 필수(첫 배정 제외), 등급·목표일 변경은 타임라인 기록 */
    @Schema(name = "IssueUpdateRequest")
    public record Update(
        String title,
        @Pattern(regexp = "HIGH|MID|LOW") String grade,
        LocalDate targetDate,
        Boolean clearTargetDate,
        String response,
        Long assigneeUserId,
        String assignee,
        String reason
    ) {}

    /** CLOSED(해결)는 resolution 필수, CLOSED에서 다시 여는 것은 reason 필수 */
    @Schema(name = "IssueStatusRequest")
    public record ChangeStatus(
        @NotBlank @Pattern(regexp = "OPEN|IN_PROGRESS|CLOSED") String status,
        String resolution,
        String reason
    ) {}
}
