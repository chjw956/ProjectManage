package com.example.projtrack.auth.dto;

import java.util.List;

/** 관리자 콘솔 사용자 항목. roles: SYS_ADMIN, PMO, FINANCE */
public record AdminUserResponse(
    Long userId,
    String username,
    String displayName,
    String deptName,
    String employmentStatus,
    List<String> roles,
    String email,
    List<AffiliationResponse> affiliations
) {}
