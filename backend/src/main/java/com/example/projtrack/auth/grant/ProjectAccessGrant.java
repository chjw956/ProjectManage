package com.example.projtrack.auth.grant;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * 기밀 사업 열람 권한 (PMO 요청 → 사업 PM 승인, 최대 30일, 조회만).
 * status: REQUESTED, APPROVED, REJECTED, REVOKED. 유효 = APPROVED && expires_at > now
 */
@Entity
@Table(name = "project_access_grant")
@Getter
@Setter
@NoArgsConstructor
public class ProjectAccessGrant extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "grant_id")
    private Long grantId;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "grantee_user_id", nullable = false)
    private Long granteeUserId;

    @Column(name = "requested_reason", nullable = false)
    private String requestedReason;

    @Column(name = "requested_days", nullable = false)
    private int requestedDays;

    @Column(nullable = false)
    private String status;

    @Column(name = "decided_by")
    private Long decidedBy;

    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;

    @Column(name = "decision_comment")
    private String decisionComment;

    @Column(name = "expires_at")
    private OffsetDateTime expiresAt;

    @Column(name = "revoked_reason")
    private String revokedReason;

    public boolean activeAt(OffsetDateTime now) {
        return "APPROVED".equals(status) && expiresAt != null && expiresAt.isAfter(now);
    }
}
