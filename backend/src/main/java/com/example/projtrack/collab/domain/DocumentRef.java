package com.example.projtrack.collab.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** 문서 링크 ↔ 대상 연결. ref_type: PROJECT, EVENT, DECISION, TASK, ISSUE, COMMENT, PAYMENT, OBLIGATION */
@Entity
@Table(name = "document_ref")
@Getter
@Setter
@NoArgsConstructor
public class DocumentRef extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "ref_id")
    private Long refId;

    @Column(name = "document_id", nullable = false)
    private Long documentId;

    @Column(name = "ref_type", nullable = false)
    private String refType;

    @Column(name = "ref_entity_id", nullable = false)
    private Long refEntityId;

    public DocumentRef(Long documentId, String refType, Long refEntityId) {
        this.documentId = documentId;
        this.refType = refType;
        this.refEntityId = refEntityId;
    }
}
