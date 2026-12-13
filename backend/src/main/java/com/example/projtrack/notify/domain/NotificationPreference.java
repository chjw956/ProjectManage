package com.example.projtrack.notify.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;

/** 사용자별 수신 설정. 기본값과 다른 것만 저장한다 (slice-notify.md §C·§D) */
@Entity
@Table(name = "notification_preference")
@IdClass(NotificationPreference.Key.class)
@Getter
@Setter
@NoArgsConstructor
public class NotificationPreference extends AuditableEntity {

    public record Key(Long userId, String type, String channel) implements Serializable {
        public Key() { this(null, null, null); }
    }

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Id
    @Column(name = "type")
    private String type;

    @Id
    @Column(name = "channel")
    private String channel;

    @Column(nullable = false)
    private boolean enabled;

    public NotificationPreference(Long userId, String type, String channel, boolean enabled) {
        this.userId = userId;
        this.type = type;
        this.channel = channel;
        this.enabled = enabled;
    }
}
