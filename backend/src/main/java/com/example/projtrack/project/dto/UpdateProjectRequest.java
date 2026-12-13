package com.example.projtrack.project.dto;

import java.time.LocalDate;

/**
 * 사업 정보 수정 (slice-admin.md §B, 결정 A-6). 보내지 않은(null) 값은 유지한다.
 * 기간·보안등급·주관 부서가 바뀌면 {@code reason} 필수.
 *
 * @param clearStartDate / clearEndDate true면 그 날짜를 비운다
 * @param securityLevel  NORMAL, CONFIDENTIAL, SECRET
 */
public record UpdateProjectRequest(
    String name,
    String phase,
    String summary,
    LocalDate startDate,
    LocalDate endDate,
    Boolean clearStartDate,
    Boolean clearEndDate,
    String securityLevel,
    String ownerDeptCode,
    String reason
) {}
