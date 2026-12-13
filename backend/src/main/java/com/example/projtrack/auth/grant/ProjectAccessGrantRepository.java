package com.example.projtrack.auth.grant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;

public interface ProjectAccessGrantRepository extends JpaRepository<ProjectAccessGrant, Long> {

    @Query("""
        select count(g) > 0 from ProjectAccessGrant g
        where g.projectId = :projectId and g.granteeUserId = :userId
          and g.status = 'APPROVED' and g.expiresAt > :now
        """)
    boolean existsActive(Long projectId, Long userId, OffsetDateTime now);

    /** 목록 판정용: 사용자의 유효한 권한이 있는 사업 ID */
    @Query("""
        select g.projectId from ProjectAccessGrant g
        where g.granteeUserId = :userId and g.status = 'APPROVED' and g.expiresAt > :now
          and g.projectId in :projectIds
        """)
    List<Long> findActiveProjectIds(Long userId, Collection<Long> projectIds, OffsetDateTime now);

    List<ProjectAccessGrant> findByProjectIdOrderByCreatedAtDesc(Long projectId);

    List<ProjectAccessGrant> findByGranteeUserIdOrderByCreatedAtDesc(Long granteeUserId);

    List<ProjectAccessGrant> findByProjectIdAndGranteeUserIdOrderByCreatedAtDesc(Long projectId, Long userId);

    /** 만료됐는데 아직 감사 로그에 남기지 않은 승인 건 (회수된 건은 status가 REVOKED라 빠진다) */
    @Query("""
        select g from ProjectAccessGrant g
        where g.status = 'APPROVED' and g.expiresAt <= :now and g.expiryAuditedAt is null
        order by g.expiresAt, g.grantId
        """)
    List<ProjectAccessGrant> findExpiredUnaudited(OffsetDateTime now);

    boolean existsByProjectIdAndGranteeUserIdAndStatus(Long projectId, Long userId, String status);
}
