package com.example.projtrack.collab.repository;

import com.example.projtrack.collab.domain.DocumentRef;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DocumentRefRepository extends JpaRepository<DocumentRef, Long> {

    Optional<DocumentRef> findByDocumentIdAndRefTypeAndRefEntityId(Long documentId, String refType, Long refEntityId);

    long countByDocumentId(Long documentId);

    List<DocumentRef> findByRefTypeAndRefEntityIdIn(String refType, Collection<Long> refIds);

    /** 대상별 첨부 수 (보드 카드용) */
    @Query("""
        select r.refEntityId, count(r) from DocumentRef r
        where r.refType = :refType and r.refEntityId in :refIds
        group by r.refEntityId
        """)
    List<Object[]> countByTargets(String refType, Collection<Long> refIds);
}
