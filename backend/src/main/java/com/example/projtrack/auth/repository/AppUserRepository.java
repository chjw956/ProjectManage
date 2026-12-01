package com.example.projtrack.auth.repository;

import com.example.projtrack.auth.domain.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    Optional<AppUser> findByUsername(String username);

    Optional<AppUser> findByEmpNo(String empNo);

    List<AppUser> findByDeptCodeAndDeptHeadTrueAndEmploymentStatus(String deptCode, String employmentStatus);

    long countByEmploymentStatus(String employmentStatus);
}
