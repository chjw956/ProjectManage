package com.example.projtrack.collab.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;

/** 관찰자: 대상에 새 댓글이 달리면 알림을 받는다 */
@Entity
@Table(name = "watcher")
@IdClass(Watcher.Key.class)
@Getter
@Setter
@NoArgsConstructor
public class Watcher extends AuditableEntity {

    public record Key(String targetType, Long targetId, Long userId) implements Serializable {
        public Key() { this(null, null, null); }
    }

    @Id
    @Column(name = "target_type")
    private String targetType;

    @Id
    @Column(name = "target_id")
    private Long targetId;

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    public Watcher(Long projectId, String targetType, Long targetId, Long userId) {
        this.projectId = projectId;
        this.targetType = targetType;
        this.targetId = targetId;
        this.userId = userId;
    }
}
