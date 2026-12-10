package com.example.projtrack.auth.ehr;

import java.time.OffsetDateTime;

/**
 * status: RUNNING, SUCCESS, FAILED, ABORTED.
 * dryRun이 true면 반영하지 않은 회차이고, 생성·갱신·회수·부서 이동 건수는 <b>예정</b> 건수다.
 */
public record EhrSyncRunResponse(
    Long runId,
    OffsetDateTime startedAt,
    OffsetDateTime finishedAt,
    String status,
    boolean dryRun,
    Integer fetchedCount,
    Integer createdCount,
    Integer updatedCount,
    Integer revokedCount,
    Integer deptChangedCount,
    Integer failedCount,
    String message
) {
    static EhrSyncRunResponse of(EhrSyncRun r) {
        return new EhrSyncRunResponse(r.getRunId(), r.getStartedAt(), r.getFinishedAt(), r.getStatus(), r.isDryRun(),
            r.getFetchedCount(), r.getCreatedCount(), r.getUpdatedCount(), r.getRevokedCount(),
            r.getDeptChangedCount(), r.getFailedCount(), r.getMessage());
    }
}
