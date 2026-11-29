package com.example.projtrack.auth.ehr;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

/** e-HR 동기화 실행 이력. status: RUNNING, SUCCESS, FAILED, ABORTED */
@Entity
@Table(name = "ehr_sync_run")
@Getter
@Setter
@NoArgsConstructor
public class EhrSyncRun extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "run_id")
    private Long runId;

    @Column(name = "started_at", nullable = false)
    private OffsetDateTime startedAt;

    @Column(name = "finished_at")
    private OffsetDateTime finishedAt;

    @Column(nullable = false)
    private String status;

    @Column(name = "fetched_count")
    private Integer fetchedCount;

    @Column(name = "created_count")
    private Integer createdCount;

    @Column(name = "updated_count")
    private Integer updatedCount;

    @Column(name = "revoked_count")
    private Integer revokedCount;

    @Column(name = "dept_changed_count")
    private Integer deptChangedCount;

    @Column(name = "failed_count")
    private Integer failedCount;

    private String message;
}
