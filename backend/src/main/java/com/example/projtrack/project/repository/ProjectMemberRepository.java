package com.example.projtrack.project.repository;

import com.example.projtrack.project.domain.ProjectMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;

public interface ProjectMemberRepository extends JpaRepository<ProjectMember, Long> {

    List<ProjectMember> findByProjectProjectId(Long projectId);

    boolean existsByProjectProjectIdAndUserId(Long projectId, Long userId);

    /** 권한 판정용: 한 사업에서 사용자의 참여 이력 전체 (활성 여부는 AccessPolicy가 판정) */
    List<ProjectMember> findByProjectProjectIdAndUserId(Long projectId, Long userId);

    /** 목록 권한 판정용: 사용자의 모든 참여 이력 */
    @Query("select m from ProjectMember m join fetch m.project where m.userId = :userId")
    List<ProjectMember> findByUserIdWithProject(Long userId);

    /** 활성 참여: 투입일이 지났고(당일 포함) left_at이 없거나 오늘보다 뒤 (AccessPolicy.activeRoles와 같은 기준) */
    @Query("""
        select m from ProjectMember m join fetch m.project
        where m.userId = :userId and m.joinedAt <= :today
          and (m.leftAt is null or m.leftAt > :today)
        """)
    List<ProjectMember> findActiveByUserId(Long userId, LocalDate today);

    /** 끝나지 않은 참여: left_at이 없거나 오늘보다 뒤 (투입 예정 포함). 권한 회수 대상 */
    @Query("""
        select m from ProjectMember m join fetch m.project
        where m.userId = :userId and (m.leftAt is null or m.leftAt > :today)
        """)
    List<ProjectMember> findNotEndedByUserId(Long userId, LocalDate today);

    @Query("""
        select m from ProjectMember m
        where m.project.projectId = :projectId and m.role = :role
          and m.joinedAt <= :today
          and (m.leftAt is null or m.leftAt > :today)
        """)
    List<ProjectMember> findActiveByProjectAndRole(Long projectId, String role, LocalDate today);
}
