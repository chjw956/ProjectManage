package com.example.projtrack.auth.audit;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.OffsetDateTime;
import java.util.List;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    boolean existsByActorUserIdAndProjectIdAndActionAndOccurredAtAfter(
        Long actorUserId, Long projectId, String action, OffsetDateTime after);

    boolean existsByActorUserIdAndActionAndOccurredAtAfter(Long actorUserId, String action, OffsetDateTime after);

    boolean existsByActorUsernameAndProjectIdAndActionAndOccurredAtAfter(
        String actorUsername, Long projectId, String action, OffsetDateTime after);

    boolean existsByActorUsernameAndProjectIdIsNullAndActionAndOccurredAtAfter(
        String actorUsername, String action, OffsetDateTime after);

    List<AuditLog> findByProjectIdOrderByOccurredAtDesc(Long projectId);

    List<AuditLog> findByActorUserIdOrderByOccurredAtDesc(Long actorUserId);
}
