package com.example.projtrack.gov.repository;

import com.example.projtrack.gov.domain.GovGrant;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface GovGrantRepository extends JpaRepository<GovGrant, Long> {
    Optional<GovGrant> findByProjectId(Long projectId);
}
