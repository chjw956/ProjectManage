package com.example.projtrack.weekly;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.weekly.dto.WeeklyDtos;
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

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 주간 업데이트·보고서 초안·미작성 알림 (slice-collab-work §G) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class WeeklyServiceTest {

    @Autowired WeeklyUpdateService weeklyService;
    @Autowired WeeklyReportService reportService;
    @Autowired WeeklyReminderService reminderService;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    Project p;
    AppUser pm;
    AppUser dev;
    final String thisWeek = WeekCalculator.weekOf(LocalDate.now());

    @BeforeEach
    void setUp() {
        p = project(em, "가상 주간 사업", "INTERNAL", "NORMAL", "D700");
        pm = activeUser(em, "wpm", "D700");
        dev = activeUser(em, "wdev", "D700");
        member(em, p, pm, "PM");
        member(em, p, dev, "MEMBER");
        loginAs(dev);
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private WeeklyDtos.Submit form(String week, String done) {
        return new WeeklyDtos.Submit(week, done, "- 통합 테스트", null, null);
    }

    private List<Map<String, Object>> weeklyEvents() {
        em.flush();
        return jdbc.queryForList("SELECT summary, importance FROM timeline_event WHERE project_id = ? AND type = 'WEEKLY' ORDER BY event_id",
            p.getProjectId());
    }

    @Test
    @DisplayName("제출: 이번 주로 저장, 타임라인 WEEKLY(중요도 2, 한 일 첫 줄)")
    void submit() {
        WeeklyDtos.Update u = weeklyService.submit(p.getProjectId(), form(null, "- 가상 모듈 개발 완료\n- 코드 리뷰"));
        assertThat(u.week()).isEqualTo(thisWeek);
        assertThat(u.authorName()).isEqualTo(dev.getDisplayName());
        assertThat(weeklyEvents()).singleElement().satisfies(e -> {
            assertThat(e.get("summary")).isEqualTo("주간 업데이트(" + thisWeek + "): 가상 모듈 개발 완료");
            assertThat(((Number) e.get("importance")).intValue()).isEqualTo(2);
        });
    }

    @Test
    @DisplayName("같은 주 재제출: 1건 유지, 처음 이벤트는 그대로 두고 수정 이벤트(중요도 0)를 덧붙임")
    void resubmitSameWeek() {
        weeklyService.submit(p.getProjectId(), form(null, "초안"));
        weeklyService.submit(p.getProjectId(), form(thisWeek, "수정본"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM weekly_update WHERE project_id = ?", Integer.class, p.getProjectId()))
            .isEqualTo(1);
        var ev = weeklyEvents();
        assertThat(ev).hasSize(2);
        assertThat(ev.get(0).get("summary")).isEqualTo("주간 업데이트(" + thisWeek + "): 초안");
        assertThat(ev.get(1).get("summary")).isEqualTo("주간 업데이트(" + thisWeek + ") 수정: 수정본");
        assertThat(((Number) ev.get(1).get("importance")).intValue()).isZero();

        var overview = weeklyService.overview(p.getProjectId());
        assertThat(overview.current().doneText()).isEqualTo("수정본");
        assertThat(overview.history()).hasSize(1);
    }

    @Test
    @DisplayName("지난주는 허용, 그 이전·다음 주·빈 폼은 400")
    void weekRules() {
        String prev = WeekCalculator.previous(thisWeek);
        assertThat(weeklyService.submit(p.getProjectId(), form(prev, "지난주 늦게 작성")).week()).isEqualTo(prev);
        assertThatThrownBy(() -> weeklyService.submit(p.getProjectId(), form(WeekCalculator.previous(prev), "오래됨")))
            .isInstanceOf(IllegalArgumentException.class);
        String next = WeekCalculator.weekOf(LocalDate.now().plusWeeks(1));
        assertThatThrownBy(() -> weeklyService.submit(p.getProjectId(), form(next, "미래")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> weeklyService.submit(p.getProjectId(), new WeeklyDtos.Submit(null, " ", null, "이슈만", null)))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("한 일");
    }

    @Test
    @DisplayName("쓰기 권한 없는 팀장은 제출 불가, 조회는 가능")
    void deptHeadReadOnly() {
        weeklyService.submit(p.getProjectId(), form(null, "한 일"));
        AppUser head = user(em, "whead", "D700", true, "ACTIVE");
        loginAs(head);
        assertThat(weeklyService.overview(p.getProjectId()).current()).isNotNull();
        assertThatThrownBy(() -> weeklyService.submit(p.getProjectId(), form(null, "팀장")))
            .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("보고서 초안: 볼 수 있는 사업만, 작성 사업 본문 + 미작성 목록")
    void report() {
        weeklyService.submit(p.getProjectId(), new WeeklyDtos.Submit(null, "가상 개발 완료", "테스트", "장비 요청", "단계: 설계 → 개발"));
        Project quiet = project(em, "가상 조용한 사업", "INTERNAL", "NORMAL", "D700");
        member(em, quiet, dev, "MEMBER");
        Project hidden = project(em, "가상 남의 사업", "INTERNAL", "NORMAL", "D999");
        em.flush();

        WeeklyDtos.Report r = reportService.report(null);
        assertThat(r.week()).isEqualTo(thisWeek);
        assertThat(r.submittedCount()).isEqualTo(1);
        assertThat(r.missingProjects()).contains("가상 조용한 사업").doesNotContain(hidden.getName());
        assertThat(r.markdown())
            .contains("## 가상 주간 사업")
            .contains("- 상태 변경: 단계: 설계 → 개발")
            .contains("**이번 주 한 일**\n\n가상 개발 완료")
            .contains("**이슈·요청**\n\n장비 요청")
            .contains("## 미작성")
            .doesNotContain("가상 남의 사업");
        assertThatThrownBy(() -> reportService.report("2026-49")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("미작성 알림: 업데이트 없는 진행 중 사업의 활성 PM에게만, 종료 사업 제외")
    void reminder() {
        Project ended = project(em, "가상 종료 사업", "INTERNAL", "NORMAL", "D700");
        ended.setEndDate(LocalDate.now().minusMonths(1));
        member(em, ended, pm, "PM");
        Project done = project(em, "가상 작성 사업", "INTERNAL", "NORMAL", "D700");
        member(em, done, pm, "PM");
        member(em, done, dev, "MEMBER");
        weeklyService.submit(done.getProjectId(), form(null, "작성함"));
        em.flush();

        reminderService.remindMissing(LocalDate.now());
        em.flush();
        List<Map<String, Object>> sent = jdbc.queryForList(
            "SELECT project_id, recipient_id FROM notification WHERE type = 'WEEKLY_REMINDER' AND project_id IN (?, ?, ?)",
            p.getProjectId(), ended.getProjectId(), done.getProjectId());
        assertThat(sent).singleElement().satisfies(n -> {
            assertThat(((Number) n.get("project_id")).longValue()).isEqualTo(p.getProjectId());
            assertThat(((Number) n.get("recipient_id")).longValue()).isEqualTo(pm.getUserId());
        });
    }
}
