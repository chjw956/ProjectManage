package com.example.projtrack.wbs.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Task 단건 응답 DTO. */
public record TaskResponse(
    Long taskId,
    Long projectId,
    Long parentId,          // null → 공정
    String name,
    String dept,
    String assignee,
    Long assigneeUserId,    // 사용자로 지정된 담당자 (외부 인력·이전 데이터는 null)
    int progress,
    String status,          // PENDING, IN_PROGRESS, REVIEW, DONE
    String priority,        // HIGH, MID, LOW 또는 null
    boolean delayed,
    LocalDate plannedStart,
    LocalDate plannedEnd,
    LocalDate actualStart,
    LocalDate actualEnd,
    int sortOrder,
    boolean work,
    BigDecimal amount
) {}
