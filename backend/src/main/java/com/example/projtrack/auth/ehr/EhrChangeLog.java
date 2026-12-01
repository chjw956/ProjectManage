package com.example.projtrack.auth.ehr;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** e-HR 동기화로 바뀐 사용자 정보 기록. change_type: CREATED, DEPT_CHANGED, STATUS_CHANGED, POSITION_CHANGED, PROFILE_CHANGED */
@Entity
@Table(name = "ehr_change_log")
@Getter
@Setter
@NoArgsConstructor
public class EhrChangeLog extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "change_id")
    private Long changeId;

    @Column(name = "run_id", nullable = false)
    private Long runId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "change_type", nullable = false)
    private String changeType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "before_state")
    private String beforeState;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "after_state")
    private String afterState;
}
