package com.example.projtrack.auth.repository;

import com.example.projtrack.auth.domain.AppUserRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface AppUserRoleRepository extends JpaRepository<AppUserRole, Long> {

    List<AppUserRole> findByUserId(Long userId);

    /** 재직 중인 해당 역할 사용자 ID */
    @Query("""
        select r.userId from AppUserRole r, AppUser u
        where r.userId = u.userId and r.role = :role and u.employmentStatus = 'ACTIVE'
        """)
    List<Long> findActiveUserIdsByRole(String role);
}
