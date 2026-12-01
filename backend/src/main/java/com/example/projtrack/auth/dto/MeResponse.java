package com.example.projtrack.auth.dto;

import java.util.List;

/** 현재 사용자 (GET /api/v1/me). employmentStatus: ACTIVE, LEAVE, RETIRED */
public record MeResponse(
    Long userId,
    String username,
    String displayName,
    String deptName,
    boolean deptHead,
    String employmentStatus,
    List<String> roles
) {}
