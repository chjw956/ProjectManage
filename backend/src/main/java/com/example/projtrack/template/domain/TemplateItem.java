package com.example.projtrack.template.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 템플릿 항목: PROCESS(공정), TASK(세부 Task, 상위 공정 필수), MILESTONE, OBLIGATION(정부사업), BUDGET_LINE(정부사업).
 * 날짜는 기준점(START·END) + 오프셋(일).
 */
@Entity
@Table(name = "template_item")
@Getter
@Setter
@NoArgsConstructor
public class TemplateItem extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "item_id")
    private Long itemId;

    @Column(name = "template_id", nullable = false)
    private Long templateId;

    @Column(nullable = false)
    private String kind;

    @Column(name = "parent_item_id")
    private Long parentItemId;

    @Column(nullable = false)
    private String name;

    private String dept;

    @Column(nullable = false)
    private String anchor = "START";

    @Column(name = "start_offset")
    private Integer startOffset;

    @Column(name = "end_offset")
    private Integer endOffset;

    @Column(name = "milestone_type")
    private String milestoneType;

    @Column(name = "obligation_type")
    private String obligationType;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    /** 의무 일정 항목에 추가로 넣을 증빙 유형 (기본 증빙 규칙에 더한다, 결정 A-7) */
    @ElementCollection
    @CollectionTable(name = "template_item_evidence", joinColumns = @JoinColumn(name = "item_id"))
    @Column(name = "evidence_type_id")
    private Set<Long> evidenceTypeIds = new LinkedHashSet<>();
}
