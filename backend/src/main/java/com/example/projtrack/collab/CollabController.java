package com.example.projtrack.collab;

import com.example.projtrack.collab.dto.CollabDtos.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Collab", description = "공통 댓글·관찰자·첨부 (Task·이슈·결정)")
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@RequiredArgsConstructor
public class CollabController {

    private final CommentService commentService;
    private final WatcherService watcherService;
    private final AttachmentService attachmentService;

    @Operation(operationId = "listComments", summary = "댓글 목록 (조회 권한)")
    @GetMapping("/comments")
    public List<CommentResponse> listComments(@PathVariable Long projectId,
                                              @RequestParam String targetType, @RequestParam Long targetId) {
        return commentService.list(projectId, targetType, targetId);
    }

    @Operation(operationId = "createComment", summary = "댓글 작성 (조회 권한, @계정 멘션)")
    @PostMapping("/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public CommentWriteResponse createComment(@PathVariable Long projectId, @RequestBody @Valid CreateCommentRequest req) {
        return commentService.create(projectId, req.targetType(), req.targetId(), req.parentCommentId(), req.body());
    }

    @Operation(operationId = "editComment", summary = "댓글 수정 (작성자)")
    @PatchMapping("/comments/{commentId}")
    public CommentResponse editComment(@PathVariable Long projectId, @PathVariable Long commentId,
                                       @RequestBody @Valid EditCommentRequest req) {
        return commentService.edit(projectId, commentId, req.body());
    }

    @Operation(operationId = "deleteComment", summary = "댓글 삭제 (작성자, 흔적 남김)")
    @DeleteMapping("/comments/{commentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteComment(@PathVariable Long projectId, @PathVariable Long commentId) {
        commentService.delete(projectId, commentId);
    }

    @Operation(operationId = "listWatchers", summary = "관찰자 목록")
    @GetMapping("/watchers")
    public List<UserRef> listWatchers(@PathVariable Long projectId,
                                      @RequestParam String targetType, @RequestParam Long targetId) {
        return watcherService.list(projectId, targetType, targetId);
    }

    @Operation(operationId = "setMyWatch", summary = "내 관찰 등록·해제")
    @PutMapping("/watchers/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setMyWatch(@PathVariable Long projectId, @RequestBody @Valid WatchRequest req) {
        watcherService.setMine(projectId, req.targetType(), req.targetId(), req.watching());
    }

    @Operation(operationId = "listAttachments", summary = "첨부 목록 (원본 링크)")
    @GetMapping("/attachments")
    public List<AttachmentResponse> listAttachments(@PathVariable Long projectId,
                                                    @RequestParam String targetType, @RequestParam Long targetId) {
        return attachmentService.list(projectId, targetType, targetId);
    }

    @Operation(operationId = "addAttachment", summary = "첨부 추가 (쓰기 권한, NAS 경로 또는 URL)")
    @PostMapping("/attachments")
    @ResponseStatus(HttpStatus.CREATED)
    public AttachmentResponse addAttachment(@PathVariable Long projectId, @RequestBody @Valid CreateAttachmentRequest req) {
        return attachmentService.add(projectId, req.targetType(), req.targetId(), req.title(), req.source(), req.location());
    }

    @Operation(operationId = "removeAttachment", summary = "첨부 떼기 (쓰기 권한)")
    @DeleteMapping("/attachments/{documentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeAttachment(@PathVariable Long projectId, @PathVariable Long documentId,
                                 @RequestParam String targetType, @RequestParam Long targetId) {
        attachmentService.remove(projectId, targetType, targetId, documentId);
    }
}
