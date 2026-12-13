package com.example.projtrack.evidence.repository;

import com.example.projtrack.evidence.domain.EvidenceItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface EvidenceItemRepository extends JpaRepository<EvidenceItem, Long> {

    List<EvidenceItem> findByProjectIdOrderByEvidenceItemIdAsc(Long projectId);

    List<EvidenceItem> findByTargetTypeAndTargetIdInOrderByEvidenceItemIdAsc(String targetType, Collection<Long> targetIds);

    boolean existsByTargetTypeAndTargetIdAndEvidenceTypeId(String targetType, Long targetId, Long evidenceTypeId);
}
