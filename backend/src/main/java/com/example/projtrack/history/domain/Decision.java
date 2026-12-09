package com.example.projtrack.history.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

/**
 * 결정 로그 (design 4.4, slice-collab-work §E). 결정은 고치지 않는다:
 * 바꿀 때는 새 결정을 등록하고 이전 결정을 CHANGED + successor로 잇고, 그만둘 때는 DISCARDED(사유 필수).
 * status: VALID, CHANGED, DISCARDED
 */
@Entity
@Table(name = "decision")
@Getter
@Setter
@NoArgsConstructor
public class Decision extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "decision_id")
    private Long decisionId;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    /** 결정 ↔ 타임라인 DECISION 이벤트 1:1 */
    @Column(name = "event_id")
    private Long eventId;

    @Column(name = "decision_date", nullable = false)
    private LocalDate decisionDate;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    @Column(columnDefinition = "TEXT")
    private String background;

    @Column(columnDefinition = "TEXT")
    private String alternatives;

    /** 선택 이유 (필수, 원칙 "결정은 이유와 함께") */
    @Column(columnDefinition = "TEXT")
    private String reason;

    /** 결정자 표시 이름 (이전 데이터는 이것만 있다) */
    private String decider;

    @Column(name = "decider_user_id")
    private Long deciderUserId;

    @Column(columnDefinition = "TEXT")
    private String impact;

    @Column(nullable = false)
    private String status = "VALID";

    @Column(name = "successor_id")
    private Long successorId;

    @Column(name = "discarded_reason", columnDefinition = "TEXT")
    private String discardedReason;
}
