package com.example.projtrack.auth.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** 부서 (e-HR 동기화). */
@Entity
@Table(name = "dept")
@Getter
@Setter
@NoArgsConstructor
public class Dept extends AuditableEntity {

    @Id
    @Column(name = "dept_code")
    private String deptCode;

    @Column(name = "dept_name", nullable = false)
    private String deptName;

    @Column(name = "parent_dept_code")
    private String parentDeptCode;

    @Column(nullable = false)
    private boolean active = true;
}
