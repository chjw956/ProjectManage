package com.example.projtrack.gov.repository;

import com.example.projtrack.gov.domain.Obligation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface ObligationRepository extends JpaRepository<Obligation, Long> {

    List<Obligation> findByGrantIdOrderByDeadlineAscObligationIdAsc(Long grantId);

    List<Obligation> findByGrantIdInAndDeadlineBetweenOrderByDeadlineAscObligationIdAsc(
        Collection<Long> grantIds, LocalDate from, LocalDate to);

    /** 알림 대상 후보: 미완료이고 기한이 [from, to] */
    List<Obligation> findByDoneDateIsNullAndDeadlineBetween(LocalDate from, LocalDate to);

    /** 기한 초과(미완료 + 오늘 > 기한) 건수 — 상태 신호용 */
    @Query("""
        SELECT count(o) FROM Obligation o, GovGrant g
        WHERE o.grantId = g.grantId AND g.projectId = :projectId
          AND o.doneDate IS NULL AND o.deadline < :today
        """)
    long countOverdue(@Param("projectId") Long projectId, @Param("today") LocalDate today);
}
