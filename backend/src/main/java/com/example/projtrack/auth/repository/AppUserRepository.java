package com.example.projtrack.auth.repository;

import com.example.projtrack.auth.domain.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    Optional<AppUser> findByUsername(String username);

    Optional<AppUser> findByUsernameIgnoreCase(String username);

    Optional<AppUser> findByEmpNo(String empNo);

    List<AppUser> findByDeptCodeAndDeptHeadTrueAndEmploymentStatus(String deptCode, String employmentStatus);

    long countByEmploymentStatus(String employmentStatus);

    /** 이름·계정·부서 부분 일치 (q는 소문자로 정규화해서 넘긴다, 빈 문자열이면 전체) */
    @org.springframework.data.jpa.repository.Query("""
        select u from AppUser u
        where :q = '' or lower(u.displayName) like concat('%', :q, '%')
           or lower(u.username) like concat('%', :q, '%')
           or lower(coalesce(u.dept, '')) like concat('%', :q, '%')
        order by u.displayName
        """)
    List<AppUser> search(String q);
}
