package com.example.projtrack.evidence.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * 증빙 체크리스트 항목: 대상(집행 항목·의무 일정)에 필요한 증빙 1건.
 * 상태(MISSING·SUBMITTED·CONFIRMED·NOT_APPLICABLE)는 사람이 바꾸고, "누락"은 계산한다 ({@code EvidenceCalculator}).
 * 파일은 공통 첨부(ref_type = EVIDENCE).
 */
@Entity
@Table(name = "evidence_item")
@Getter
@Setter
@NoArgsConstructor
public class EvidenceItem extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "evidence_item_id")
    private Long evidenceItemId;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "target_type", nullable = false, length = 20)
    private String targetType;

    @Column(name = "target_id", nullable = false)
    private Long targetId;

    @Column(name = "evidence_type_id", nullable = false)
    private Long evidenceTypeId;

    @Column(nullable = false, length = 20)
    private String status = "MISSING";

    @Column(name = "na_reason", columnDefinition = "TEXT")
    private String naReason;

    @Column(name = "confirmed_by")
    private Long confirmedBy;

    @Column(name = "confirmed_at")
    private OffsetDateTime confirmedAt;
}
