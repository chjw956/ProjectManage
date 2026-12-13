package com.example.projtrack.admin;

import java.time.OffsetDateTime;
import java.util.List;

/** 감사 로그 조회 결과 (slice-admin.md §D). 사업은 ID·이름만 */
public record AuditLogPage(List<AuditLogRow> items, long total, int page, int size) {

    public record AuditLogRow(
        Long auditId,
        OffsetDateTime occurredAt,
        Long actorUserId,
        String actorUsername,
        String actorName,       // 계정이 없으면 null
        String action,
        Long projectId,
        String projectName,     // 사업이 없으면 null
        String basis,           // PMO, GRANT 등
        String target,
        String detail           // JSON 문자열
    ) {}
}
