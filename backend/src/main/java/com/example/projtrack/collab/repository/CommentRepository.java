package com.example.projtrack.collab.repository;

import com.example.projtrack.collab.domain.Comment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;

public interface CommentRepository extends JpaRepository<Comment, Long> {

    List<Comment> findByTargetTypeAndTargetIdOrderByCreatedAtAsc(String targetType, Long targetId);

    List<Comment> findByTargetTypeAndTargetIdIn(String targetType, Collection<Long> targetIds);

    /** 대상별 삭제되지 않은 댓글 수 (보드 카드용) */
    @Query("""
        select c.targetId, count(c) from Comment c
        where c.targetType = :targetType and c.targetId in :targetIds and c.deletedAt is null
        group by c.targetId
        """)
    List<Object[]> countByTargets(String targetType, Collection<Long> targetIds);

    /** 나를 멘션한 최근 댓글 (내 업무) */
    @Query("""
        select c from Comment c, CommentMention m
        where m.commentId = c.commentId and m.userId = :userId
          and c.deletedAt is null and c.createdAt >= :since
        order by c.createdAt desc
        """)
    List<Comment> findMentioning(Long userId, OffsetDateTime since);
}
