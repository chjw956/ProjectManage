package com.example.projtrack.gov.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 정부사업 협약 정보. 사업당 1개 (project_id UNIQUE) */
@Entity
@Table(name = "gov_grant")
@Getter
@Setter
@NoArgsConstructor
public class GovGrant extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "grant_id")
    private Long grantId;

    @Column(name = "project_id", nullable = false, unique = true)
    private Long projectId;

    @Column(name = "task_no", length = 100)
    private String taskNo;

    @Column(length = 300)
    private String agency;

    @Column(name = "agreement_start")
    private LocalDate agreementStart;

    @Column(name = "agreement_end")
    private LocalDate agreementEnd;

    /** 정부출연금 (원) */
    @Column(name = "gov_amount", precision = 15)
    private BigDecimal govAmount;

    /** 기업부담금 (원) */
    @Column(name = "company_amount", precision = 15)
    private BigDecimal companyAmount;
}
