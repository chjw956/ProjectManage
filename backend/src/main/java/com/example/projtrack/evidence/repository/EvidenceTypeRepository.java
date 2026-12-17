package com.example.projtrack.evidence.repository;

import com.example.projtrack.evidence.domain.EvidenceType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface EvidenceTypeRepository extends JpaRepository<EvidenceType, Long> {

    List<EvidenceType> findAllByOrderBySortOrderAscEvidenceTypeIdAsc();

    List<EvidenceType> findByActiveTrueAndDefaultTargetOrderBySortOrderAscEvidenceTypeIdAsc(String defaultTarget);

    boolean existsByCode(String code);

    java.util.Optional<EvidenceType> findByCode(String code);
}
