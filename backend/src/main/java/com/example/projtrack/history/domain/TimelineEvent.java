package com.example.projtrack.history.domain;

import com.example.projtrack.common.AuditableEntity;
import com.example.projtrack.project.domain.Project;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDate;

@Entity
@Table(name = "timeline_event")
@Getter
@Setter
@NoArgsConstructor
public class TimelineEvent extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "event_id")
    private Long eventId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @Column(name = "event_date", nullable = false)
    private LocalDate eventDate;

    @Column(nullable = false)
    private String type;

    @Column(nullable = false)
    private String summary;

    /** 행위자(actor). V1의 author 컬럼이 담당 */
    private String author;

    @Column(nullable = false)
    private String source = "MANUAL";   // MANUAL, AUTO

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(nullable = false)
    /** 0 = 잦은 진행 기록(카드 정방향 이동), 1 = 일반 변경(기본), 2 = 주요 사건 (slice-collab-work §A) */
    private int importance = 1;

    // ---- V2 추가 필드 ----

    /** 변경 전 상태 (JSON 직렬화 문자열) */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "before_state")
    private String beforeState;

    /** 변경 후 상태 (JSON 직렬화 문자열) */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "after_state")
    private String afterState;

    private String reason;

    @Column(name = "ref_type")
    private String refType;             // TASK, MILESTONE, PROJECT, ...

    @Column(name = "ref_entity_id")
    private Long refEntityId;

    /** 연동으로 들어온 기록의 외부 ID (V16). 같은 사업·같은 외부 ID는 한 번만 */
    @Column(name = "external_ref")
    private String externalRef;
}
