package com.example.projtrack.wbs.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 상태 변경 요청.
 * 상태 변경 (PENDING → IN_PROGRESS → REVIEW → DONE). 정방향은 사유 없음, 되돌림은 reason 필수 — 서비스 계층에서 검증 (결정 D-5).
 */
public record ChangeStatusRequest(
    @NotBlank String newStatus,
    String reason
) {}
