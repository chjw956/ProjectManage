package com.example.projtrack.collab.domain;

import com.example.projtrack.common.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;

@Entity
@Table(name = "comment_mention")
@IdClass(CommentMention.Key.class)
@Getter
@Setter
@NoArgsConstructor
public class CommentMention extends AuditableEntity {

    public record Key(Long commentId, Long userId) implements Serializable {
        public Key() { this(null, null); }
    }

    @Id
    @Column(name = "comment_id")
    private Long commentId;

    @Id
    @Column(name = "user_id")
    private Long userId;

    public CommentMention(Long commentId, Long userId) {
        this.commentId = commentId;
        this.userId = userId;
    }
}
