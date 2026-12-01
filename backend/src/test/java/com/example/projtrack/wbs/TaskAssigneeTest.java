package com.example.projtrack.wbs;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.project.domain.Project;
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
import org.springframework.transaction.annotation.Transactional;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Task 담당자 사용자 지정 (slice-collab-base §E, 결정 D-5 담당 부분) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class TaskAssigneeTest {

    @Autowired TaskService taskService;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    Project p;
    AppUser pm, a, b;
    Task task;

    @BeforeEach
    void setUp() {
        p = project(em, "가상 배정 사업", "INTERNAL", "NORMAL", "D100");
        pm = activeUser(em, "pm", "D100");
        a = activeUser(em, "a", "D100");
        b = activeUser(em, "b", "D100");
        member(em, p, pm, "PM");
        member(em, p, a, "MEMBER");
        member(em, p, b, "MEMBER");
        loginAs(pm);
        Task proc = taskService.createProcess(p.getProjectId(), "공정", null, null, null, null);
        task = taskService.createSubTask(p.getProjectId(), proc.getTaskId(), "업무", null, null, null, null);
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private long events() {
        em.flush();
        return jdbc.queryForObject("SELECT count(*) FROM timeline_event WHERE project_id = ? AND type = 'MEMBER_CHANGED'",
            Long.class, p.getProjectId());
    }

    private long assignedNotifications(AppUser u) {
        em.flush();
        return jdbc.queryForObject("SELECT count(*) FROM notification WHERE recipient_id = ? AND type = 'TASK_ASSIGNED'",
            Long.class, u.getUserId());
    }

    @Test
    @DisplayName("첫 배정(미지정 → A): 사유 없이 가능, 이름도 채움, 타임라인 없음, A에게 알림")
    void firstAssignment() {
        Task t = taskService.updateTask(p.getProjectId(), task.getTaskId(), null, null, null, a.getUserId(), null);

        assertThat(t.getAssigneeUserId()).isEqualTo(a.getUserId());
        assertThat(t.getAssignee()).isEqualTo(a.getDisplayName());
        assertThat(events()).isZero();
        assertThat(assignedNotifications(a)).isEqualTo(1);
    }

    @Test
    @DisplayName("담당 변경(A → B): 사유 필수, MEMBER_CHANGED, B에게 알림")
    void reassignment() {
        taskService.updateTask(p.getProjectId(), task.getTaskId(), null, null, null, a.getUserId(), null);
        assertThatThrownBy(() -> taskService.updateTask(p.getProjectId(), task.getTaskId(), null, null, null, b.getUserId(), " "))
            .isInstanceOf(IllegalArgumentException.class);

        taskService.updateTask(p.getProjectId(), task.getTaskId(), null, null, null, b.getUserId(), "업무 재분배");
        assertThat(events()).isEqualTo(1);
        assertThat(assignedNotifications(b)).isEqualTo(1);
    }

    @Test
    @DisplayName("사업 참여자가 아닌 사람은 담당자로 지정할 수 없음")
    void nonMemberRejected() {
        AppUser outsider = activeUser(em, "outsider", "D900");
        assertThatThrownBy(() -> taskService.updateTask(p.getProjectId(), task.getTaskId(), null, null, null, outsider.getUserId(), null))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("외부 인력(문자열) 첫 배정도 사유 없음, 사용자 연결 없음")
    void externalFirstAssignment() {
        Task t = taskService.updateTask(p.getProjectId(), task.getTaskId(), null, null, "협력사 홍대리", null);
        assertThat(t.getAssignee()).isEqualTo("협력사 홍대리");
        assertThat(t.getAssigneeUserId()).isNull();
        assertThat(events()).isZero();
    }

    @Test
    @DisplayName("본인을 담당자로 지정하면 알림을 보내지 않음")
    void selfAssignmentNoNotification() {
        taskService.updateTask(p.getProjectId(), task.getTaskId(), null, null, null, pm.getUserId(), null);
        assertThat(assignedNotifications(pm)).isZero();
    }
}
