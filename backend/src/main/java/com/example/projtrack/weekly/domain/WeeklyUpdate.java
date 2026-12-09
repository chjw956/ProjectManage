package com.example.projtrack.weekly.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** 주간 업데이트 (design 4.7). 사업·ISO 주차(예: 2026-W49)당 1건, 다시 내면 수정 */
@Entity
@Table(name = "weekly_update")
@Getter
@Setter
@NoArgsConstructor
public class WeeklyUpdate extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "update_id")
    private Long updateId;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "event_id")
    private Long eventId;

    @Column(name = "week_no", nullable = false)
    private String weekNo;

    @Column(name = "done_text", columnDefinition = "TEXT")
    private String doneText;

    @Column(name = "todo_text", columnDefinition = "TEXT")
    private String todoText;

    @Column(name = "issues_text", columnDefinition = "TEXT")
    private String issuesText;

    /** 상태 변경 메모 (있을 때만, 최대 200자: 예 "단계: 설계 → 개발") */
    @Column(name = "status_change")
    private String statusChange;

    @Column(name = "author_user_id")
    private Long authorUserId;
}
