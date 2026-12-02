package com.example.projtrack.wbs;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.collab.CommentService;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.wbs.domain.Task;
import com.example.projtrack.wbs.dto.BoardResponse;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 칸반 보드 (slice-collab-work §B, S2-2) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class BoardServiceTest {

    static final LocalDate TODAY = LocalDate.now();

    @Autowired BoardService service;
    @Autowired TaskService taskService;
    @Autowired CommentService commentService;
    @PersistenceContext EntityManager em;

    Project p;
    Task procWithChildren, leafProc, late, oldDone, recentDone;

    @BeforeEach
    void setUp() {
        p = project(em, "가상 보드 사업", "INTERNAL", "NORMAL", "D100");
        AppUser pm = activeUser(em, "pm", "D100");
        member(em, p, pm, "PM");
        loginAs(pm);
        procWithChildren = taskService.createProcess(p.getProjectId(), "공정A", null, null, null, null);
        leafProc = taskService.createProcess(p.getProjectId(), "하위 없는 공정", null, null, null, null);
        late = taskService.createSubTask(p.getProjectId(), procWithChildren.getTaskId(), "늦은 카드", null, null,
            TODAY.minusDays(20), TODAY.minusDays(2));
        oldDone = taskService.createSubTask(p.getProjectId(), procWithChildren.getTaskId(), "오래전 완료", null, null, null, null);
        recentDone = taskService.createSubTask(p.getProjectId(), procWithChildren.getTaskId(), "최근 완료", null, null, null, null);
        taskService.changeStatus(p.getProjectId(), oldDone.getTaskId(), "DONE", null);
        taskService.changeStatus(p.getProjectId(), recentDone.getTaskId(), "DONE", null);
        oldDone.setActualEnd(TODAY.minusDays(30));
        em.flush();
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private BoardResponse.Card card(BoardResponse b, Task t) {
        return b.cards().stream().filter(c -> c.taskId().equals(t.getTaskId())).findFirst().orElse(null);
    }

    @Test
    @DisplayName("카드: 세부 Task + 하위 없는 공정, 하위 있는 공정은 카드가 아님")
    void cardsAreLeaves() {
        var b = service.board(p.getProjectId(), false);
        assertThat(card(b, procWithChildren)).isNull();
        assertThat(card(b, leafProc)).isNotNull();
        assertThat(card(b, late).processName()).isEqualTo("공정A");
    }

    @Test
    @DisplayName("완료 열: 최근 14일만, 나머지는 숨긴 수로 / includeAllDone이면 전체")
    void doneColumn() {
        var b = service.board(p.getProjectId(), false);
        assertThat(card(b, recentDone)).isNotNull();
        assertThat(card(b, oldDone)).isNull();
        assertThat(b.doneHidden()).isEqualTo(1);
        assertThat(card(service.board(p.getProjectId(), true), oldDone)).isNotNull();
    }

    @Test
    @DisplayName("지연·D-day 계산(공통 규칙: 양수 = 지남), 댓글 수")
    void computedFields() {
        commentService.create(p.getProjectId(), "TASK", late.getTaskId(), null, "언제 끝나나요?");
        var c = card(service.board(p.getProjectId(), false), late);
        assertThat(c.delayed()).isTrue();
        assertThat(c.dDay()).isEqualTo(2);
        assertThat(c.commentCount()).isEqualTo(1);
        assertThat(c.attachmentCount()).isZero();
    }

    @Test
    @DisplayName("조회 권한이 없으면 403")
    void permission() {
        loginAs(activeUser(em, "out", "D900"));
        assertThatThrownBy(() -> service.board(p.getProjectId(), false)).isInstanceOf(AccessDeniedException.class);
    }
}
