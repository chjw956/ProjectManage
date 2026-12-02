package com.example.projtrack.collab.repository;

import com.example.projtrack.collab.domain.CommentMention;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface CommentMentionRepository extends JpaRepository<CommentMention, CommentMention.Key> {

    List<CommentMention> findByCommentIdIn(Collection<Long> commentIds);

    void deleteByCommentIdIn(Collection<Long> commentIds);
}
