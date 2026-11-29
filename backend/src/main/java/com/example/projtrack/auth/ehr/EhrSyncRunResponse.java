package com.example.projtrack.auth.ehr;

import java.time.OffsetDateTime;

/** status: RUNNING, SUCCESS, FAILED, ABORTED */
public record EhrSyncRunResponse(
    Long runId,
    OffsetDateTime startedAt,
    OffsetDateTime finishedAt,
    String status,
    Integer fetchedCount,
    Integer createdCount,
    Integer updatedCount,
    Integer revokedCount,
    Integer deptChangedCount,
    Integer failedCount,
    String message
) {
    static EhrSyncRunResponse of(EhrSyncRun r) {
        return new EhrSyncRunResponse(r.getRunId(), r.getStartedAt(), r.getFinishedAt(), r.getStatus(),
            r.getFetchedCount(), r.getCreatedCount(), r.getUpdatedCount(), r.getRevokedCount(),
            r.getDeptChangedCount(), r.getFailedCount(), r.getMessage());
    }
}
