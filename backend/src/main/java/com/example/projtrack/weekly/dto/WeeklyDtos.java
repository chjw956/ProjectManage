package com.example.projtrack.weekly.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/** 주간 업데이트 (slice-collab-work §G) */
public final class WeeklyDtos {

    private WeeklyDtos() {}

    /** week 미지정이면 이번 주. 이번 주·지난주만 받는다. 4칸 중 한 일·할 일 중 하나는 필수 */
    @Schema(name = "WeeklySubmitRequest")
    public record Submit(
        String week,
        String doneText,
        String todoText,
        String issuesText,
        @Size(max = 200) String statusChange
    ) {}

    @Schema(name = "WeeklyUpdateResponse")
    public record Update(
        Long updateId,
        String week,
        LocalDate weekStart,
        String doneText,
        String todoText,
        String issuesText,
        String statusChange,
        String authorName,
        OffsetDateTime submittedAt,
        OffsetDateTime updatedAt
    ) {}

    /** current = 이번 주 업데이트(없으면 null), history = 최근 12주 (이번 주 포함, 최신순) */
    @Schema(name = "WeeklyOverview")
    public record Overview(String currentWeek, LocalDate currentWeekStart, Update current, List<Update> history) {}

    /** 팀 주간 보고서 초안: 마크다운 + 미작성 사업 */
    @Schema(name = "WeeklyReport")
    public record Report(String week, LocalDate weekStart, String markdown, int submittedCount, List<String> missingProjects) {}
}
