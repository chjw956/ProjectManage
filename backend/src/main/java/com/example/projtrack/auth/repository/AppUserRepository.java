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

    /** 이메일(대소문자 무시). 사람 = 이메일 (V21 유일 인덱스) */
    Optional<AppUser> findFirstByEmailIgnoreCase(String email);

    /**
     * 그 부서의 재직 중인 팀장. 소속(app_user_affiliation)이 있으면 재직 중인 소속 중 하나라도 그 부서 팀장이면 해당하고,
     * 소속이 없는 사용자는 app_user 값으로 본다 (V21).
     */
    @org.springframework.data.jpa.repository.Query("""
        select u from AppUser u
        where u.employmentStatus = 'ACTIVE' and (
              exists (select 1 from AppUserAffiliation a
                      where a.userId = u.userId and a.deptCode = :deptCode
                        and a.deptHead = true and a.employmentStatus = 'ACTIVE')
           or (not exists (select 1 from AppUserAffiliation a2 where a2.userId = u.userId)
               and u.deptCode = :deptCode and u.deptHead = true))
        """)
    List<AppUser> findActiveDeptHeads(String deptCode);

    long countByEmploymentStatus(String employmentStatus);

    /** 이름·계정·이메일·부서 부분 일치 (q는 소문자로 정규화해서 넘긴다, 빈 문자열이면 전체) */
    @org.springframework.data.jpa.repository.Query("""
        select u from AppUser u
        where :q = '' or lower(u.displayName) like concat('%', :q, '%')
           or lower(u.username) like concat('%', :q, '%')
           or lower(u.email) like concat('%', :q, '%')
           or lower(coalesce(u.dept, '')) like concat('%', :q, '%')
        order by u.displayName
        """)
    List<AppUser> search(String q);
}
