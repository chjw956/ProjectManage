package com.example.projtrack.auth.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** 전역 역할 (ADMIN, FINANCE, GOV_MANAGER). 시스템 관리자가 지정한다. */
@Entity
@Table(name = "app_user_role")
@Getter
@Setter
@NoArgsConstructor
public class AppUserRole extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "user_role_id")
    private Long userRoleId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false)
    private String role;

    public AppUserRole(Long userId, String role) {
        this.userId = userId;
        this.role = role;
    }
}
