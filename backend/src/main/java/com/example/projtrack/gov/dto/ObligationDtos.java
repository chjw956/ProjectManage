package com.example.projtrack.gov.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/** 정부사업 의무 일정 (slice-evidence.md §A·§B) */
public final class ObligationDtos {

    private ObligationDtos() {}

    /** 등록·수정. 수정에서 기한이 바뀌면 {@code reason} 필수 */
    @Schema(name = "ObligationRequest")
    public record Request(
        @NotNull @Pattern(regexp = "REPORT|SETTLEMENT|OUTCOME|OTHER") String type,
        @NotBlank @Size(max = 300) String title,
        @NotNull LocalDate deadline,
        String memo,
        @Size(max = 1000) String reason
    ) {}

    /** 완료 처리. 완료일 미지정이면 오늘, 제출본 링크는 http·https */
    @Schema(name = "ObligationCompleteRequest")
    public record CompleteRequest(LocalDate doneDate, @Size(max = 2000) String submissionUrl) {}

    @Schema(name = "ObligationReopenRequest")
    public record ReopenRequest(@NotBlank @Size(max = 1000) String reason) {}

    /** status: PENDING 대기 / DONE 완료 / OVERDUE 기한 초과 (계산). dDay: 음수 = 남은 일수 */
    @Schema(name = "ObligationResponse")
    public record Item(
        Long obligationId, Long projectId, String projectName, String type, String title,
        LocalDate deadline, LocalDate doneDate, String submissionUrl, String memo,
        String status, long dDay
    ) {}

    @Schema(name = "ObligationList")
    public record ListResponse(List<Item> items, boolean canEdit, boolean hasGrant) {}
}
