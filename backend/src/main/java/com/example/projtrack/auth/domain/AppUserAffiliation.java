package com.example.projtrack.auth.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * 사용자의 소속 1개 = e-HR 사번 1개 (V21). 본사·자회사 겸직이면 한 사용자에 2행.
 * 동기화가 e-HR 값으로 통째로 맞춘다. 소관 팀장 판정은 재직 중인 소속 전체로 한다.
 */
@Entity
@Table(name = "app_user_affiliation")
@Getter
@Setter
@NoArgsConstructor
public class AppUserAffiliation extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "affiliation_id")
    private Long affiliationId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "emp_no", nullable = false, unique = true)
    private String empNo;

    /** HQ(본사) | SUB(자회사) */
    @Column(nullable = false)
    private String company;

    @Column(name = "dept_code")
    private String deptCode;

    @Column(name = "dept_name")
    private String deptName;

    @Column(name = "rank_name")
    private String rankName;

    @Column(name = "position_code")
    private String positionCode;

    @Column(name = "is_dept_head", nullable = false)
    private boolean deptHead;

    /** ACTIVE, LEAVE, RETIRED */
    @Column(name = "employment_status", nullable = false)
    private String employmentStatus;
}
