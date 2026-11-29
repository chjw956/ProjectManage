package com.example.projtrack.auth.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * 사용자. username은 AD 로그인 계정, 나머지 인사 정보는 e-HR 배치로 동기화한다.
 * 권한 검사는 이 로컬 값만 읽는다 (요청 중 e-HR 호출 없음).
 */
@Entity
@Table(name = "app_user")
@Getter
@Setter
@NoArgsConstructor
public class AppUser extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "user_id")
    private Long userId;

    @Column(nullable = false, unique = true)
    private String username;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(nullable = false)
    private String email;

    /** 부서명 (표시용) */
    private String dept;

    @Column(name = "emp_no", unique = true)
    private String empNo;

    @Column(name = "dept_code")
    private String deptCode;

    @Column(name = "rank_name")
    private String rankName;

    @Column(name = "position_code")
    private String positionCode;

    @Column(name = "is_dept_head", nullable = false)
    private boolean deptHead;

    /** ACTIVE, LEAVE, RETIRED */
    @Column(name = "employment_status", nullable = false)
    private String employmentStatus = "ACTIVE";

    @Column(name = "ehr_synced_at")
    private OffsetDateTime ehrSyncedAt;
}
