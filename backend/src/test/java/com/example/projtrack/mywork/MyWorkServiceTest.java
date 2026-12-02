package com.example.projtrack.mywork;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.history.domain.Issue;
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
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;

/** 내 업무 (slice-collab-base §G) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class MyWorkServiceTest {

    static final LocalDate TODAY = LocalDate.now();

    @Autowired MyWorkService service;
    @PersistenceContext EntityManager em;

    AppUser me, other;
    Project mine, left;
    Task proc;

    @BeforeEach
    void setUp() {
        me = activeUser(em, "me", "D100");
        other = activeUser(em, "other", "D100");
        mine = project(em, "가상 내 사업", "INTERNAL", "NORMAL", "D100");
        left = project(em, "가상 떠난 사업", "INTERNAL", "NORMAL", "D100");
        member(em, mine, me, "PM");
        member(em, left, me, "MEMBER", LocalDate.of(2020, 1, 1));   // 참여 종료
        proc = task(mine, null, "공정", null, null, "PENDING");
        loginAs(me);
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private Task task(Project p, Task parent, String name, AppUser assignee, LocalDate end, String status) {
        Task t = new Task();
        t.setProject(p);
        t.setParent(parent);
        t.setName(name);
        t.setAssigneeUserId(assignee == null ? null : assignee.getUserId());
        t.setPlannedStart(end == null ? null : end.minusDays(10));
        t.setPlannedEnd(end);
        t.setStatus(status);
        em.persist(t);
        em.flush();
        return t;
    }

    @Test
    @DisplayName("배정 업무: 내 미완료 세부 Task만, 지연 먼저·마감 빠른 순 / 7일 내 마감 구분")
    void assignedAndDueSoon() {
        task(mine, proc, "먼 마감", me, TODAY.plusDays(30), "IN_PROGRESS");
        task(mine, proc, "곧 마감", me, TODAY.plusDays(3), "PENDING");
        task(mine, proc, "지난 마감", me, TODAY.minusDays(2), "IN_PROGRESS");
        task(mine, proc, "완료", me, TODAY.plusDays(1), "DONE");
        task(mine, proc, "남의 일", other, TODAY.plusDays(1), "PENDING");
        Task leftProc = task(left, null, "공정", null, null, "PENDING");
        task(left, leftProc, "떠난 사업 일", me, TODAY.plusDays(1), "PENDING");

        var r = service.myWork();

        assertThat(r.assigned()).extracting(MyWorkResponse.WorkItem::name)
            .containsExactly("지난 마감", "곧 마감", "먼 마감");
        assertThat(r.assigned().get(0).delayed()).isTrue();
        assertThat(r.assigned().get(1).processName()).isEqualTo("공정");
        assertThat(r.dueSoon()).extracting(MyWorkResponse.WorkItem::name).containsExactly("지난 마감", "곧 마감");
    }

    @Test
    @DisplayName("내가 PM인 사업의 위험 신호: 상급 이슈가 있으면 주의로 표시")
    void pmRisks() {
        Issue i = new Issue();
        i.setProject(mine);
        i.setTitle("가상 상급 이슈");
        i.setGrade("HIGH");
        i.setStatus("OPEN");
        i.setOccurredAt(TODAY.minusDays(1));
        em.persist(i);
        em.flush();

        var r = service.myWork();

        assertThat(r.pmRisks()).singleElement().satisfies(risk -> {
            assertThat(risk.projectId()).isEqualTo(mine.getProjectId());
            assertThat(risk.status()).isIn("CAUTION", "DANGER");
            assertThat(risk.reasons()).isNotEmpty();
        });
    }

    @Test
    @DisplayName("배정도 위험도 없으면 빈 목록")
    void empty() {
        var r = service.myWork();
        assertThat(r.assigned()).isEmpty();
        assertThat(r.dueSoon()).isEmpty();
    }

    @Test
    @DisplayName("나를 멘션한 글: 최근 댓글이 사업·대상 이름과 함께 나옴")
    void mentionsSection(@Autowired com.example.projtrack.collab.CommentService commentService) {
        member(em, mine, other, "MEMBER");
        Task card = task(mine, proc, "멘션 카드", me, TODAY.plusDays(5), "PENDING");
        loginAs(other);
        commentService.create(mine.getProjectId(), "TASK", card.getTaskId(), null, "@" + me.getUsername() + " 검토 부탁드려요");
        loginAs(me);

        var r = service.myWork();

        assertThat(r.mentions()).singleElement().satisfies(m -> {
            assertThat(m.projectName()).isEqualTo("가상 내 사업");
            assertThat(m.targetName()).isEqualTo("멘션 카드");
            assertThat(m.excerpt()).contains("검토 부탁드려요");
        });
    }
}
