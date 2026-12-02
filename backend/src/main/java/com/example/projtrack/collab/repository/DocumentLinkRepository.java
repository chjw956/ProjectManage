package com.example.projtrack.collab.repository;

import com.example.projtrack.collab.domain.DocumentLink;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface DocumentLinkRepository extends JpaRepository<DocumentLink, Long> {

    @Query("""
        select d from DocumentLink d, DocumentRef r
        where r.documentId = d.documentId and r.refType = :refType and r.refEntityId = :refId
        order by d.documentId
        """)
    List<DocumentLink> findAttached(String refType, Long refId);
}
