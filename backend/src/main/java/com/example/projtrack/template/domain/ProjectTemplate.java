package com.example.projtrack.template.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** 사업 템플릿 (PMO 관리, slice-admin.md §E) */
@Entity
@Table(name = "project_template")
@Getter
@Setter
@NoArgsConstructor
public class ProjectTemplate extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "template_id")
    private Long templateId;

    @Column(nullable = false)
    private String name;

    @Column(name = "project_type", nullable = false)
    private String projectType;          // INTERNAL, GOV

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "default_months", nullable = false)
    private int defaultMonths = 12;

    @Column(nullable = false)
    private boolean active = true;
}
