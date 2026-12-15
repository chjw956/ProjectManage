package com.example.projtrack.auth.dto;

import java.util.List;

/**
 * 현재 사용자 (GET /api/v1/me). employmentStatus: ACTIVE, LEAVE, RETIRED.
 * deptName = 대표 소속, affiliations = 재직 중인 소속 전체(본사·자회사 겸직이면 2개, V21), deptHead = 소속 중 하나라도 팀장
 */
public record MeResponse(
    Long userId,
    String username,
    String displayName,
    String deptName,
    boolean deptHead,
    String employmentStatus,
    List<String> roles,
    String email,
    List<AffiliationResponse> affiliations
) {}
