package com.example.projtrack.collab;

import com.example.projtrack.auth.CurrentUserProvider;
import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.policy.UserContext;
import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.collab.domain.Comment;
import com.example.projtrack.collab.domain.CommentMention;
import com.example.projtrack.collab.dto.CollabDtos.CommentResponse;
import com.example.projtrack.collab.dto.CollabDtos.CommentWriteResponse;
import com.example.projtrack.collab.dto.CollabDtos.UserRef;
import com.example.projtrack.collab.repository.CommentMentionRepository;
import com.example.projtrack.collab.repository.CommentRepository;
import com.example.projtrack.notify.NotificationService;
import com.example.projtrack.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 공통 댓글·멘션 (slice-collab-work §C).
 *
 * <ul>
 *   <li>조회·작성: 그 사업의 조회 권한(팀장 코멘트 포함, 기밀 마스킹 대상 불가, 결정 S2-3)</li>
 *   <li>수정·삭제: 작성자 본인. 삭제는 흔적을 남긴다</li>
 *   <li>멘션: 본문의 {@code @계정}. 사업을 볼 수 없는 사람에게는 알림을 보내지 않고 응답으로 알린다</li>
 *   <li>알림: 멘션 → MENTIONED, 그 외 관찰자 → COMMENT_ADDED (작성자·멘션 수신자 제외)</li>
 *   <li>댓글은 타임라인에 넣지 않는다</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Transactional
public class CommentService {

    /** @계정 (계정 문자: 영문·숫자·._-) */
    static final Pattern MENTION = Pattern.compile("(?<![A-Za-z0-9._-])@([A-Za-z0-9._-]{1,100})");

    private final ProjectAccessChecker accessChecker;
    private final CurrentUserProvider currentUser;
    private final TargetResolver targets;
    private final CommentRepository commentRepo;
    private final CommentMentionRepository mentionRepo;
    private final AppUserRepository userRepo;
    private final WatcherService watcherService;
    private final NotificationService notificationService;
    private final ProjectRepository projectRepo;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<CommentResponse> list(Long projectId, String targetType, Long targetId) {
        accessChecker.checkRead(projectId);
        targets.require(targetType, targetId, projectId);
        return toResponses(commentRepo.findByTargetTypeAndTargetIdOrderByCreatedAtAsc(targetType, targetId));
    }

    public CommentWriteResponse create(Long projectId, String targetType, Long targetId, Long parentId, String body) {
        accessChecker.checkRead(projectId);
        accessChecker.requireNotArchived(projectId);   // 보관 사업은 읽기 전용 (댓글 포함)
        UserContext me = accessChecker.requireActiveUser();
        var target = targets.require(targetType, targetId, projectId);
        if (parentId != null) {
            Comment parent = commentRepo.findById(parentId)
                .filter(c -> c.getTargetType().equals(targetType) && c.getTargetId().equals(targetId))
                .orElseThrow(() -> new IllegalArgumentException("같은 대상의 댓글에만 답글을 달 수 있습니다."));
            if (parent.getParentCommentId() != null) {
                throw new IllegalArgumentException("답글에는 답글을 달 수 없습니다 (1단계까지).");
            }
        }

        Comment c = new Comment();
        c.setProjectId(projectId);
        c.setTargetType(targetType);
        c.setTargetId(targetId);
        c.setParentCommentId(parentId);
        c.setAuthorUserId(me.userId());
        c.setBody(body.strip());
        commentRepo.saveAndFlush(c);

        // 멘션 해석: 사업을 볼 수 있는 재직자만 알림
        Set<Long> mentioned = new LinkedHashSet<>();
        List<String> unreachable = new ArrayList<>();
        for (String username : mentionedUsernames(c.getBody())) {
            Optional<AppUser> u = userRepo.findByUsername(username);
            if (u.isEmpty() || u.get().getUserId().equals(me.userId())) {
                if (u.isEmpty()) unreachable.add(username);
                continue;
            }
            if (accessChecker.canRead(currentUser.toContext(u.get()), projectId)) {
                mentioned.add(u.get().getUserId());
            } else {
                unreachable.add(username);
            }
        }
        mentioned.forEach(uid -> mentionRepo.save(new CommentMention(c.getCommentId(), uid)));

        // 관찰자 자동 등록: 작성자, 멘션된 사람
        watcherService.add(projectId, targetType, targetId, me.userId());
        mentioned.forEach(uid -> watcherService.add(projectId, targetType, targetId, uid));

        String projectName = projectRepo.findById(projectId).map(p -> p.getName()).orElse("");
        String authorName = userRepo.findById(me.userId()).map(AppUser::getDisplayName).orElse(me.username());
        String where = "'" + projectName + "' " + targetLabel(targetType) + " '" + target.name() + "'";
        String excerpt = excerpt(c.getBody());
        notificationService.send(mentioned, projectId, "MENTIONED",
            authorName + "님이 " + where + "에서 회원님을 언급했습니다: " + excerpt);

        Set<Long> others = new LinkedHashSet<>(watcherService.watcherIds(targetType, targetId));
        others.remove(me.userId());
        others.removeAll(mentioned);
        others.removeIf(uid -> userRepo.findById(uid)
            .map(u -> !accessChecker.canRead(currentUser.toContext(u), projectId)).orElse(true));
        notificationService.send(others, projectId, "COMMENT_ADDED",
            authorName + "님이 " + where + "에 댓글을 남겼습니다: " + excerpt);

        return new CommentWriteResponse(toResponses(List.of(c)).getFirst(), unreachable);
    }

    public CommentResponse edit(Long projectId, Long commentId, String body) {
        accessChecker.checkRead(projectId);
        accessChecker.requireNotArchived(projectId);   // 보관 사업은 읽기 전용 (댓글 포함)
        Comment c = ownComment(projectId, commentId);
        c.setBody(body.strip());
        c.setEditedAt(OffsetDateTime.now(clock));
        commentRepo.saveAndFlush(c);
        return toResponses(List.of(c)).getFirst();
    }

    /** 삭제는 흔적을 남긴다 (본문은 응답에서 숨김) */
    public void delete(Long projectId, Long commentId) {
        accessChecker.checkRead(projectId);
        accessChecker.requireNotArchived(projectId);   // 보관 사업은 읽기 전용 (댓글 포함)
        Comment c = ownComment(projectId, commentId);
        c.setDeletedAt(OffsetDateTime.now(clock));
        commentRepo.save(c);
    }

    // -------------------------------------------------------------------------

    private Comment ownComment(Long projectId, Long commentId) {
        Long me = accessChecker.requireActiveUser().userId();
        Comment c = commentRepo.findById(commentId)
            .filter(x -> x.getProjectId().equals(projectId))
            .orElseThrow(() -> new NoSuchElementException("Comment not found: " + commentId));
        if (c.getDeletedAt() != null) {
            throw new IllegalArgumentException("삭제된 댓글입니다.");
        }
        if (!c.getAuthorUserId().equals(me)) {
            throw new AccessDeniedException("본인이 쓴 댓글만 고치거나 지울 수 있습니다.");
        }
        return c;
    }

    static List<String> mentionedUsernames(String body) {
        var m = MENTION.matcher(body);
        Set<String> names = new LinkedHashSet<>();
        while (m.find()) names.add(m.group(1));
        return List.copyOf(names);
    }

    List<CommentResponse> toResponses(List<Comment> comments) {
        if (comments.isEmpty()) return List.of();
        var ids = comments.stream().map(Comment::getCommentId).toList();
        Map<Long, List<Long>> mentionsBy = mentionRepo.findByCommentIdIn(ids).stream()
            .collect(Collectors.groupingBy(CommentMention::getCommentId,
                Collectors.mapping(CommentMention::getUserId, Collectors.toList())));
        Set<Long> userIds = new HashSet<>();
        comments.forEach(c -> userIds.add(c.getAuthorUserId()));
        mentionsBy.values().forEach(userIds::addAll);
        Map<Long, UserRef> users = userRepo.findAllById(userIds).stream()
            .collect(Collectors.toMap(AppUser::getUserId, WatcherService::ref));
        return comments.stream().map(c -> {
            boolean deleted = c.getDeletedAt() != null;
            return new CommentResponse(c.getCommentId(), c.getTargetType(), c.getTargetId(), c.getParentCommentId(),
                users.get(c.getAuthorUserId()), deleted ? null : c.getBody(), deleted, c.getEditedAt() != null,
                c.getCreatedAt(), c.getEditedAt(),
                deleted ? List.of() : mentionsBy.getOrDefault(c.getCommentId(), List.of()).stream()
                    .map(users::get).filter(Objects::nonNull).toList());
        }).toList();
    }

    static String targetLabel(String type) {
        return switch (type) {
            case "TASK" -> "업무";
            case "ISSUE" -> "이슈";
            case "DECISION" -> "결정";
            case "PAYMENT" -> "집행 항목";
            default -> type;
        };
    }

    static String excerpt(String body) {
        String one = body.replaceAll("\\s+", " ").strip();
        return one.length() > 60 ? one.substring(0, 60) + "…" : one;
    }
}
