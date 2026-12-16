package com.example.projtrack.evidence.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** 증빙 유형 코드표 (PMO 관리, 결정 D-8). 지우지 않고 active=false로 끈다 */
@Entity
@Table(name = "evidence_type")
@Getter
@Setter
@NoArgsConstructor
public class EvidenceType extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "evidence_type_id")
    private Long evidenceTypeId;

    @Column(nullable = false, length = 50, unique = true)
    private String code;

    @Column(nullable = false, length = 100)
    private String name;

    /** PAYMENT·OBLIGATION이면 그 대상을 등록할 때 미제출로 자동 추가. null이면 수동으로만 */
    @Column(name = "default_target", length = 20)
    private String defaultTarget;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(nullable = false)
    private boolean active = true;

    /** 챗봇 동의어 (쉼표 구분, 예: "세계,계산서"). PMO가 관리한다 (slice-evidence-qa.md Q-12) */
    @Column(length = 500)
    private String aliases;
}
