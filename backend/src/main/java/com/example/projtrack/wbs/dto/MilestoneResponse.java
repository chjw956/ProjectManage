package com.example.projtrack.wbs.dto;

import java.time.LocalDate;

/**
 * 마일스톤 응답 DTO.
 * dDay: 공통 규칙 (음수 = 남은 일수, 0 = 당일, 양수 = 지난 일수).
 */
public record MilestoneResponse(
    Long milestoneId,
    Long projectId,
    String name,
    String type,
    LocalDate plannedDate,
    LocalDate actualDate,
    String status,
    long dDay
) {}
