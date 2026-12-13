package com.example.projtrack.gov.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** 사업비 비목. 집행액·집행률은 연결된 집행 항목에서 계산한다 (저장하지 않음) */
@Entity
@Table(name = "budget_line")
@Getter
@Setter
@NoArgsConstructor
public class BudgetLine extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "line_id")
    private Long lineId;

    @Column(name = "grant_id", nullable = false)
    private Long grantId;

    @Column(name = "item_name", nullable = false, length = 200)
    private String name;

    /** 예산 (원) */
    @Column(nullable = false, precision = 15)
    private BigDecimal budget;
}
