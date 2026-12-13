package com.example.projtrack.briefing.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import java.time.OffsetDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** PM이 검수해 고정한 온보딩 브리핑 (slice-integration.md §C, 결정 I-4) */
@Entity
@Table(name = "project_briefing")
@Getter
@Setter
@NoArgsConstructor
public class ProjectBriefing extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "briefing_id")
    private Long briefingId;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    /** 고정 시점 브리핑 ({@code BriefingDtos.Briefing} JSON) */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private String snapshot;

    @Column(columnDefinition = "TEXT")
    private String note;

    @Column(name = "pinned_by", nullable = false)
    private Long pinnedBy;

    @Column(name = "pinned_at", nullable = false)
    private OffsetDateTime pinnedAt;
}
