package com.example.projtrack.collab;

import com.example.projtrack.collab.domain.Comment;
import com.example.projtrack.collab.domain.DocumentRef;
import com.example.projtrack.collab.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;

/** 대상(Task 등)이 지워질 때 댓글·멘션·관찰자·첨부 연결을 함께 정리한다 (호출자 트랜잭션 안에서) */
@Component
@RequiredArgsConstructor
public class CollabCleanup {

    private final CommentRepository commentRepo;
    private final CommentMentionRepository mentionRepo;
    private final WatcherRepository watcherRepo;
    private final DocumentRefRepository refRepo;
    private final DocumentLinkRepository linkRepo;

    @Transactional
    public void forTargets(String targetType, Collection<Long> targetIds) {
        if (targetIds.isEmpty()) return;
        List<Comment> comments = commentRepo.findByTargetTypeAndTargetIdIn(targetType, targetIds);
        List<Long> commentIds = comments.stream().map(Comment::getCommentId).toList();
        if (!commentIds.isEmpty()) {
            mentionRepo.deleteByCommentIdIn(commentIds);
            unlink("COMMENT", commentIds);
            // 답글 먼저
            commentRepo.deleteAll(comments.stream().filter(c -> c.getParentCommentId() != null).toList());
            commentRepo.flush();
            commentRepo.deleteAll(comments.stream().filter(c -> c.getParentCommentId() == null).toList());
        }
        watcherRepo.deleteByTargetTypeAndTargetIdIn(targetType, targetIds);
        unlink(targetType, targetIds);
    }

    private void unlink(String refType, Collection<Long> ids) {
        List<DocumentRef> refs = refRepo.findByRefTypeAndRefEntityIdIn(refType, ids);
        refRepo.deleteAll(refs);
        refRepo.flush();
        refs.stream().map(DocumentRef::getDocumentId).distinct()
            .filter(docId -> refRepo.countByDocumentId(docId) == 0)
            .forEach(linkRepo::deleteById);
    }
}
