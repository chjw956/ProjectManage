package com.example.projtrack.gov.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

/** 정부사업 의무 일정 (보고·정산·성과 보고). 상태(대기·완료·초과)는 저장하지 않고 계산한다 */
@Entity
@Table(name = "obligation")
@Getter
@Setter
@NoArgsConstructor
public class Obligation extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "obligation_id")
    private Long obligationId;

    @Column(name = "grant_id", nullable = false)
    private Long grantId;

    /** REPORT, SETTLEMENT, OUTCOME, OTHER */
    @Column(nullable = false, length = 20)
    private String type;

    @Column(nullable = false, length = 300)
    private String title;

    @Column(nullable = false)
    private LocalDate deadline;

    @Column(name = "done_date")
    private LocalDate doneDate;

    @Column(name = "submission_url", length = 2000)
    private String submissionUrl;

    @Column(columnDefinition = "TEXT")
    private String memo;
}
