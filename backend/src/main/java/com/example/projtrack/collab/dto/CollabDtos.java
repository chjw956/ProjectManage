package com.example.projtrack.collab.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.time.OffsetDateTime;
import java.util.List;

/** 공통 댓글·관찰자·첨부 API 요청·응답 */
public final class CollabDtos {

    private CollabDtos() {}

    public record UserRef(Long userId, String username, String displayName) {}

    /** body는 삭제된 댓글이면 null (deleted = true로 "삭제된 댓글입니다" 표시) */
    public record CommentResponse(
        Long commentId, String targetType, Long targetId, Long parentCommentId,
        UserRef author, String body, boolean deleted, boolean edited,
        OffsetDateTime createdAt, OffsetDateTime editedAt, List<UserRef> mentions
    ) {}

    /** unreachableMentions: 사업을 볼 수 없어 알림을 보내지 않은 멘션 계정 */
    public record CommentWriteResponse(CommentResponse comment, List<String> unreachableMentions) {}

    public record CreateCommentRequest(
        @NotBlank @Pattern(regexp = "TASK|ISSUE|DECISION|PAYMENT") String targetType,
        @NotNull Long targetId,
        Long parentCommentId,
        @NotBlank String body
    ) {}

    public record EditCommentRequest(@NotBlank String body) {}

    public record WatchRequest(
        @NotBlank @Pattern(regexp = "TASK|ISSUE|DECISION|PAYMENT") String targetType,
        @NotNull Long targetId,
        boolean watching
    ) {}

    /** source: NAS(location = NAS 전체 경로, 사업에 등록된 폴더 아래만) 또는 URL(http·https) */
    public record AttachmentResponse(Long documentId, String title, String source, String location, String docType) {}

    /** targetType EVIDENCE = 증빙 항목의 파일 (첨부만, 댓글·관찰 대상은 아님) */
    public record CreateAttachmentRequest(
        @NotBlank @Pattern(regexp = "TASK|ISSUE|DECISION|PAYMENT|EVIDENCE") String targetType,
        @NotNull Long targetId,
        @NotBlank String title,
        @NotBlank @Pattern(regexp = "NAS|URL") String source,
        @NotBlank String location
    ) {}
}
