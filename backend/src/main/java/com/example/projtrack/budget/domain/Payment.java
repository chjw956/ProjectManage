package com.example.projtrack.budget.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 집행 항목 (design 4.11, slice-budget.md §B). 금액은 원 단위.
 * 상태(예정·집행·지연)와 시기(설립 전·후)는 저장하지 않고 {@code PaymentCalculator}로 계산한다.
 *
 * <ul>
 *   <li>payType: ADVANCE 선금, INTERIM 중도금, FINAL 잔금, OTHER 기타</li>
 *   <li>executorType: OWN 자사, PARTNER 상대사, JOINT 양사 공동, JV 법인, null 미지정</li>
 *   <li>source: MANUAL, WA (WA 법인카드 연동은 6단계)</li>
 * </ul>
 */
@Entity
@Table(name = "payment")
@Getter
@Setter
@NoArgsConstructor
public class Payment extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "payment_id")
    private Long paymentId;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    /** 3b: 정부사업 비목 연결 */
    @Column(name = "budget_line_id")
    private Long budgetLineId;

    @Column(nullable = false, length = 300)
    private String name;

    @Column(name = "pay_type", nullable = false, length = 20)
    private String payType;

    @Column(name = "executor_type", length = 10)
    private String executorType;

    @Column(name = "planned_date")
    private LocalDate plannedDate;

    @Column(name = "planned_amount", precision = 15)
    private BigDecimal plannedAmount;

    @Column(name = "actual_date")
    private LocalDate actualDate;

    @Column(name = "actual_amount", precision = 15)
    private BigDecimal actualAmount;

    /** 입력 확인 필요 */
    @Column(name = "check_flag", nullable = false)
    private boolean checkFlag;

    @Column(name = "approval_doc_no", length = 100)
    private String approvalDocNo;

    @Column(name = "approval_doc_url", length = 2000)
    private String approvalDocUrl;

    @Column(nullable = false, length = 10)
    private String source = "MANUAL";

    @Column(columnDefinition = "TEXT")
    private String memo;
}
