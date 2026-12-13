package com.example.projtrack.project.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

@Entity
@Table(name = "project")
@Getter
@Setter
@NoArgsConstructor
public class Project extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "project_id")
    private Long projectId;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String type;                    // INTERNAL, GOV

    private String phase;


    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    private String summary;

    @Column(name = "security_level", nullable = false)
    private String securityLevel = "NORMAL"; // NORMAL, CONFIDENTIAL(대외비), SECRET(기밀)

    /** 주관 부서 코드. 팀장 조회 범위 판정에 쓴다. null이면 팀장 조회 대상 아님 */
    @Column(name = "owner_dept_code")
    private String ownerDeptCode;

    /** 보관(종료) 일시. 있으면 읽기 전용 (slice-admin.md A-2). 상태 신호와 별개 */
    @Column(name = "archived_at")
    private java.time.OffsetDateTime archivedAt;

    @Column(name = "archived_by")
    private Long archivedBy;

    @Column(name = "archived_reason", columnDefinition = "TEXT")
    private String archivedReason;

    public boolean isArchived() {
        return archivedAt != null;
    }
}
