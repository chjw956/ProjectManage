package com.example.projtrack.auth.ehr;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface EhrSyncRunRepository extends JpaRepository<EhrSyncRun, Long> {

    boolean existsByStatusAndStartedAtAfter(String status, OffsetDateTime after);

    Optional<EhrSyncRun> findFirstByStatusOrderByStartedAtDesc(String status);

    List<EhrSyncRun> findTop20ByOrderByStartedAtDesc();
}
