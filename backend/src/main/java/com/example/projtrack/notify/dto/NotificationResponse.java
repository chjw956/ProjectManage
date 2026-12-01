package com.example.projtrack.notify.dto;

import java.time.OffsetDateTime;

/** type: MEMBER_DEPT_CHANGED, PM_REVOKED */
public record NotificationResponse(
    Long notificationId,
    Long projectId,
    String type,
    String message,
    OffsetDateTime createdAt,
    OffsetDateTime readAt
) {}
