package com.example.projtrack.budget.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

/** 기준 이벤트 (예: JV 설립). 사업당 1개 (결정 B-2), 예정일은 미정(null) 허용 */
@Entity
@Table(name = "base_event")
@Getter
@Setter
@NoArgsConstructor
public class BaseEvent extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "base_event_id")
    private Long baseEventId;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(nullable = false, length = 300)
    private String name;

    @Column(name = "planned_date")
    private LocalDate plannedDate;

    @Column(columnDefinition = "TEXT")
    private String memo;
}
