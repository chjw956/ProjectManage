package com.example.projtrack.collab;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.wbs.TaskService;
import com.example.projtrack.wbs.domain.Task;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

import java.util.NoSuchElementException;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 공통 댓글·멘션·관찰자 (slice-collab-work §C, S2-3) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class CommentServiceTest {

    @Autowired CommentService service;
    @Autowired WatcherService watcherService;
    @Autowired TaskService taskService;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    Project p, other;
    AppUser pm, member, outsider;
    Task task;

    @BeforeEach
    void setUp() {
        p = project(em, "가상 댓글 사업", "INTERNAL", "NORMAL", "D100");
        other = project(em, "가상 다른 사업", "INTERNAL", "NORMAL", "D900");
        pm = activeUser(em, "pm", "D100");
        member = activeUser(em, "mem", "D100");
        outsider = activeUser(em, "out", "D900");
        member(em, p, pm, "PM");
        member(em, p, member, "MEMBER");
        loginAs(pm);
        Task proc = taskService.createProcess(p.getProjectId(), "공정", null, null, null, null);
        task = taskService.createSubTask(p.getProjectId(), proc.getTaskId(), "카드", null, null, null, null);
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private long notifications(AppUser to, String type) {
        em.flush();
        return jdbc.queryForObject("SELECT count(*) FROM notification WHERE recipient_id = ? AND type = ?",
            Long.class, to.getUserId(), type);
    }

    @Test
    @DisplayName("작성 → 목록에 나오고 작성자는 관찰자로 등록, 타임라인에는 남지 않음")
    void createAndList() {
        var r = service.create(p.getProjectId(), "TASK", task.getTaskId(), null, "진행 상황 공유합니다");

        assertThat(r.comment().body()).isEqualTo("진행 상황 공유합니다");
        assertThat(r.comment().author().userId()).isEqualTo(pm.getUserId());
        assertThat(service.list(p.getProjectId(), "TASK", task.getTaskId())).hasSize(1);
        assertThat(watcherService.list(p.getProjectId(), "TASK", task.getTaskId()))
            .extracting(w -> w.userId()).contains(pm.getUserId());
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM timeline_event WHERE project_id = ?",
            Long.class, p.getProjectId())).isZero();
    }

    @Test
    @DisplayName("멘션: 볼 수 있는 사람은 MENTIONED 알림, 볼 수 없는 사람·없는 계정은 unreachable로 알려 줌")
    void mentions() {
        var r = service.create(p.getProjectId(), "TASK", task.getTaskId(), null,
            "@" + member.getUsername() + " 확인 부탁, @" + outsider.getUsername() + " 도, @nobody-x 도");

        assertThat(r.comment().mentions()).extracting(m -> m.userId()).containsExactly(member.getUserId());
        assertThat(r.unreachableMentions()).containsExactlyInAnyOrder(outsider.getUsername(), "nobody-x");
        assertThat(notifications(member, "MENTIONED")).isEqualTo(1);
        assertThat(notifications(outsider, "MENTIONED")).isZero();
    }

    @Test
    @DisplayName("관찰자에게 COMMENT_ADDED (작성자·이미 멘션 알림 받은 사람 제외)")
    void watchersNotified() {
        loginAs(member);
        service.create(p.getProjectId(), "TASK", task.getTaskId(), null, "첫 댓글");   // member 관찰자 등록
        loginAs(pm);
        service.create(p.getProjectId(), "TASK", task.getTaskId(), null, "답변입니다");

        assertThat(notifications(member, "COMMENT_ADDED")).isEqualTo(1);
        assertThat(notifications(pm, "COMMENT_ADDED")).isZero();

        service.create(p.getProjectId(), "TASK", task.getTaskId(), null, "@" + member.getUsername() + " 확인");
        assertThat(notifications(member, "COMMENT_ADDED")).isEqualTo(1);   // 이번엔 멘션 알림만
        assertThat(notifications(member, "MENTIONED")).isEqualTo(1);
    }

    @Test
    @DisplayName("조회 권한이면 작성 가능(소관 팀장) / 비참여자·기밀 마스킹 대상은 거부 (S2-3)")
    void permissions() {
        loginAs(user(em, "head", "D100", true, "ACTIVE"));
        service.create(p.getProjectId(), "TASK", task.getTaskId(), null, "팀장 코멘트");

        loginAs(outsider);
        assertThatThrownBy(() -> service.create(p.getProjectId(), "TASK", task.getTaskId(), null, "x"))
            .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("다른 사업의 대상에 다는 것 거부 (404)")
    void otherProjectTarget() {
        assertThatThrownBy(() -> service.create(other.getProjectId(), "TASK", task.getTaskId(), null, "x"))
            .isInstanceOfAny(NoSuchElementException.class, AccessDeniedException.class);
        member(em, other, pm, "PM");
        assertThatThrownBy(() -> service.create(other.getProjectId(), "TASK", task.getTaskId(), null, "x"))
            .isInstanceOf(NoSuchElementException.class);
    }

    @Test
    @DisplayName("수정·삭제는 작성자만, 삭제는 흔적(본문 숨김, deleted=true)")
    void editDelete() {
        var c = service.create(p.getProjectId(), "TASK", task.getTaskId(), null, "원문").comment();
        loginAs(member);
        assertThatThrownBy(() -> service.edit(p.getProjectId(), c.commentId(), "남이 수정"))
            .isInstanceOf(AccessDeniedException.class);

        loginAs(pm);
        assertThat(service.edit(p.getProjectId(), c.commentId(), "수정본").edited()).isTrue();
        service.delete(p.getProjectId(), c.commentId());
        var listed = service.list(p.getProjectId(), "TASK", task.getTaskId());
        assertThat(listed).singleElement().satisfies(x -> {
            assertThat(x.deleted()).isTrue();
            assertThat(x.body()).isNull();
        });
    }

    @Test
    @DisplayName("답글은 1단계까지")
    void replyDepth() {
        var root = service.create(p.getProjectId(), "TASK", task.getTaskId(), null, "질문").comment();
        var reply = service.create(p.getProjectId(), "TASK", task.getTaskId(), root.commentId(), "답").comment();
        assertThat(reply.parentCommentId()).isEqualTo(root.commentId());
        assertThatThrownBy(() -> service.create(p.getProjectId(), "TASK", task.getTaskId(), reply.commentId(), "답의 답"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("업무 카드를 지우면 댓글·멘션·관찰자도 함께 정리")
    void cleanupOnTaskDelete() {
        service.create(p.getProjectId(), "TASK", task.getTaskId(), null, "@" + member.getUsername() + " 확인");
        taskService.deleteTask(p.getProjectId(), task.getTaskId(), "중복 업무");
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM comment WHERE target_type = 'TASK' AND target_id = ?",
            Long.class, task.getTaskId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM watcher WHERE target_type = 'TASK' AND target_id = ?",
            Long.class, task.getTaskId())).isZero();
    }

    @Test
    @DisplayName("멘션 파싱: 이메일 주소 속 @는 멘션이 아님, 중복 제거")
    void parseMentions() {
        assertThat(CommentService.mentionedUsernames("메일 a@b.com 말고 @kminj 와 @kminj, @lseoy"))
            .containsExactly("kminj", "lseoy");
    }
}
