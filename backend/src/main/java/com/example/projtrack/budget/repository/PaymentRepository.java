package com.example.projtrack.budget.repository;

import com.example.projtrack.budget.domain.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    List<Payment> findByProjectIdOrderByPlannedDateAscPaymentIdAsc(Long projectId);

    /** 지연 건수 (상태 신호): 실집행일 없음 + 오늘 > 계획일 */
    @Query("SELECT count(p) FROM Payment p WHERE p.projectId = :projectId AND p.actualDate IS NULL AND p.plannedDate < :today")
    long countDelayed(@Param("projectId") Long projectId, @Param("today") LocalDate today);

    /** 여러 사업의 지연 건수 (대시보드). [projectId, count] */
    @Query("SELECT p.projectId, count(p) FROM Payment p WHERE p.projectId IN :projectIds AND p.actualDate IS NULL AND p.plannedDate < :today GROUP BY p.projectId")
    List<Object[]> countDelayedByProject(@Param("projectIds") Collection<Long> projectIds, @Param("today") LocalDate today);
}
