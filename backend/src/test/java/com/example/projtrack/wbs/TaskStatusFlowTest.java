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

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 업무 카드 상태 흐름 (slice-collab-work §A, 결정 D-5) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class TaskStatusFlowTest {

    @Autowired TaskService taskService;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    Project p;
    Task task;

    @BeforeEach
    void setUp() {
        p = project(em, "가상 카드 사업", "INTERNAL", "NORMAL", "D100");
        AppUser pm = activeUser(em, "pm", "D100");
        member(em, p, pm, "PM");
        loginAs(pm);
        Task proc = taskService.createProcess(p.getProjectId(), "공정", null, null, null, null);
        task = taskService.createSubTask(p.getProjectId(), proc.getTaskId(), "카드", null, null,
            LocalDate.now().minusDays(10), LocalDate.now().plusDays(10));
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private List<Map<String, Object>> statusEvents() {
        em.flush();
        return jdbc.queryForList(
            "SELECT reason, importance FROM timeline_event WHERE project_id = ? AND type = 'STATUS_CHANGED' ORDER BY event_id",
            p.getProjectId());
    }

    private Task move(String to, String reason) {
        return taskService.changeStatus(p.getProjectId(), task.getTaskId(), to, reason);
    }

    @Test
    @DisplayName("정방향 예정 → 진행중 → 검토 → 완료: 사유 없이, 이벤트 중요도 0")
    void forwardNoReason() {
        Task t = move("IN_PROGRESS", null);
        assertThat(t.getActualStart()).isEqualTo(LocalDate.now());
        move("REVIEW", null);
        t = move("DONE", null);
        assertThat(t.getProgress()).isEqualTo(100);
        assertThat(t.getActualEnd()).isEqualTo(LocalDate.now());

        assertThat(statusEvents()).hasSize(3)
            .allSatisfy(e -> {
                assertThat(e.get("reason")).isNull();
                assertThat(((Number) e.get("importance")).intValue()).isZero();
            });
    }

    @Test
    @DisplayName("건너뛰는 정방향(예정 → 완료)도 사유 없음")
    void skipForward() {
        assertThat(move("DONE", null).getStatus()).isEqualTo("DONE");
    }

    @Test
    @DisplayName("되돌림(검토 → 진행중): 사유 필수, 이벤트 중요도 1")
    void rollbackNeedsReason() {
        move("REVIEW", null);
        assertThatThrownBy(() -> move("IN_PROGRESS", " ")).isInstanceOf(IllegalArgumentException.class);

        move("IN_PROGRESS", "검토 의견 반영");
        var last = statusEvents().getLast();
        assertThat(last.get("reason")).isEqualTo("검토 의견 반영");
        assertThat(((Number) last.get("importance")).intValue()).isEqualTo(1);
    }

    @Test
    @DisplayName("저장 상태로 DELAYED·알 수 없는 값은 거부 (지연은 계산 값)")
    void delayedIsNotAStatus() {
        assertThatThrownBy(() -> move("DELAYED", "x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> move("FOO", "x")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("같은 상태로 다시 저장하면 이벤트 없음")
    void sameStatusNoEvent() {
        move("IN_PROGRESS", null);
        move("IN_PROGRESS", null);
        assertThat(statusEvents()).hasSize(1);
    }

    @Test
    @DisplayName("일반 변경 이벤트(일정 변경)는 기본 중요도 1")
    void otherEventsDefaultImportanceOne() {
        taskService.changeSchedule(p.getProjectId(), task.getTaskId(),
            LocalDate.now().minusDays(10), LocalDate.now().plusDays(20), "범위 확대");
        em.flush();
        Integer importance = jdbc.queryForObject(
            "SELECT importance FROM timeline_event WHERE project_id = ? AND type = 'SCHEDULE_CHANGED'",
            Integer.class, p.getProjectId());
        assertThat(importance).isEqualTo(1);
    }

    @Test
    @DisplayName("우선순위: HIGH·MID·LOW 지정, 빈 문자열이면 해제, 그 외 값 거부, 이력 없음")
    void priority() {
        Task t = taskService.updateTask(p.getProjectId(), task.getTaskId(), null, null, null, null, "HIGH", null);
        assertThat(t.getPriority()).isEqualTo("HIGH");
        t = taskService.updateTask(p.getProjectId(), task.getTaskId(), null, null, null, null, "", null);
        assertThat(t.getPriority()).isNull();
        assertThatThrownBy(() -> taskService.updateTask(p.getProjectId(), task.getTaskId(), null, null, null, null, "URGENT", null))
            .isInstanceOf(IllegalArgumentException.class);
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM timeline_event WHERE project_id = ?",
            Long.class, p.getProjectId())).isZero();
    }
}
