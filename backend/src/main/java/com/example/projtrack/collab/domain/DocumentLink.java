package com.example.projtrack.collab.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

/** 문서 링크 (원본은 링크만). source: NAS(original_url = NAS 전체 경로) 또는 URL */
@Entity
@Table(name = "document_link")
@Getter
@Setter
@NoArgsConstructor
public class DocumentLink extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "document_id")
    private Long documentId;

    @Column(name = "project_id")
    private Long projectId;

    @Column(nullable = false)
    private String title;

    @Column(name = "doc_type")
    private String docType;

    @Column(name = "original_url", nullable = false)
    private String originalUrl;

    @Column(nullable = false)
    private String source = "URL";

    @Column(name = "registered_at", nullable = false)
    private LocalDate registeredAt;
}
