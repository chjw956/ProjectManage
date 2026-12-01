package com.example.projtrack.auth.ehr;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface EhrChangeLogRepository extends JpaRepository<EhrChangeLog, Long> {

    List<EhrChangeLog> findByRunId(Long runId);

    List<EhrChangeLog> findByUserIdOrderByChangeIdAsc(Long userId);
}
