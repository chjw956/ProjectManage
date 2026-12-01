package com.example.projtrack.auth.grant;

import java.time.OffsetDateTime;

/** 기밀 열람 권한 요청·승인 내역. status: REQUESTED, APPROVED, REJECTED, REVOKED. active = 지금 유효한지 */
public record AccessGrantResponse(
    Long grantId,
    Long projectId,
    Long granteeUserId,
    String granteeName,
    String requestedReason,
    int requestedDays,
    String status,
    String decidedByName,
    OffsetDateTime decidedAt,
    String decisionComment,
    OffsetDateTime expiresAt,
    String revokedReason,
    OffsetDateTime requestedAt,
    boolean active
) {}
