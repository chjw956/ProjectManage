package com.example.projtrack.history;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.history.dto.IssueResponse;
import com.example.projtrack.project.domain.Project;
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

/** 이슈 등록·수정·해결 (slice-collab-work §D, S2-8) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class IssueWriteTest {

    @Autowired IssueService issueService;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    Project p;
    AppUser pm;
    AppUser dev;

    @BeforeEach
    void setUp() {
        p = project(em, "가상 이슈 사업", "INTERNAL", "NORMAL", "D400");
        pm = activeUser(em, "ipm", "D400");
        dev = activeUser(em, "idev", "D400");
        member(em, p, pm, "PM");
        member(em, p, dev, "MEMBER");
        loginAs(pm);
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private List<Map<String, Object>> events(String type) {
        em.flush();
        return jdbc.queryForList(
            "SELECT summary, reason, importance FROM timeline_event WHERE project_id = ? AND type = ? ORDER BY event_id",
            p.getProjectId(), type);
    }

    private List<Map<String, Object>> notifications(AppUser u) {
        em.flush();
        return jdbc.queryForList("SELECT type, message FROM notification WHERE recipient_id = ?", u.getUserId());
    }

    private IssueResponse create(String grade, Long assigneeUserId) {
        return issueService.create(p.getProjectId(), "가상 장애 대응", grade, assigneeUserId, null, LocalDate.now().plusDays(7), null);
    }

    @Test
    @DisplayName("등록: 타임라인 ISSUE_OPENED, 상급은 중요도 2, 담당자 알림·관찰자")
    void createRecordsAndNotifies() {
        IssueResponse r = create("HIGH", dev.getUserId());
        assertThat(r.status()).isEqualTo("OPEN");
        assertThat(r.assignee()).isEqualTo(dev.getDisplayName());
        assertThat(r.occurredAt()).isEqualTo(LocalDate.now());

        var ev = events("ISSUE_OPENED");
        assertThat(ev).hasSize(1);
        assertThat(ev.get(0).get("summary")).isEqualTo("이슈 등록: 가상 장애 대응 (상)");
        assertThat(((Number) ev.get(0).get("importance")).intValue()).isEqualTo(2);

        assertThat(notifications(dev)).extracting(n -> n.get("type")).containsExactly("ISSUE_ASSIGNED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM watcher WHERE target_type='ISSUE' AND target_id=?",
            Integer.class, r.issueId())).isEqualTo(2);  // 등록자 + 담당자
    }

    @Test
    @DisplayName("등록: 중급은 중요도 1, 참여자가 아닌 담당자는 400")
    void createNormalAndRejectsOutsider() {
        create("MID", null);
        assertThat(((Number) events("ISSUE_OPENED").get(0).get("importance")).intValue()).isEqualTo(1);

        AppUser outsider = activeUser(em, "iout", "D999");
        assertThatThrownBy(() -> create("LOW", outsider.getUserId()))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("활성 참여자");
    }

    @Test
    @DisplayName("쓰기 권한 없는 사용자(비참여자)는 등록 불가")
    void createNeedsWrite() {
        loginAs(activeUser(em, "istranger", "D999"));
        assertThatThrownBy(() -> create("MID", null)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("수정: 첫 배정은 사유 없음, 담당 변경은 사유 필수 → MEMBER_CHANGED")
    void assigneeRules() {
        Long id = create("MID", null).issueId();
        issueService.update(p.getProjectId(), id, null, null, null, false, null, dev.getUserId(), null, null);
        assertThat(events("MEMBER_CHANGED")).isEmpty();

        assertThatThrownBy(() -> issueService.update(p.getProjectId(), id, null, null, null, false, null, pm.getUserId(), null, null))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("사유");

        issueService.update(p.getProjectId(), id, null, null, null, false, null, pm.getUserId(), null, "업무 재분배");
        var ev = events("MEMBER_CHANGED");
        assertThat(ev).hasSize(1);
        assertThat(ev.get(0).get("reason")).isEqualTo("업무 재분배");
        assertThat((String) ev.get(0).get("summary")).contains(dev.getDisplayName() + " → " + pm.getDisplayName());
    }

    @Test
    @DisplayName("수정: 등급·목표일 변경은 ISSUE_UPDATED, 대응 방안만 바꾸면 기록 없음")
    void gradeAndTargetRecorded() {
        Long id = create("MID", null).issueId();
        issueService.update(p.getProjectId(), id, null, null, null, false, "대응 방안 갱신", null, null, null);
        assertThat(events("ISSUE_UPDATED")).isEmpty();

        IssueResponse r = issueService.update(p.getProjectId(), id, null, "HIGH", null, true, null, null, null, null);
        assertThat(r.targetDate()).isNull();
        var ev = events("ISSUE_UPDATED");
        assertThat(ev).hasSize(1);
        assertThat((String) ev.get(0).get("summary")).contains("등급 중 → 상").contains("→ 미정");
    }

    @Test
    @DisplayName("해결: 해결 내용 필수, ISSUE_RESOLVED, 해결 후 열린 목록에서 빠지고 지연 아님")
    void resolveNeedsResolution() {
        Long id = issueService.create(p.getProjectId(), "지난 이슈", "HIGH", null, null, LocalDate.now().minusDays(3), null).issueId();
        assertThat(issueService.list(p.getProjectId(), "open").get(0).overdue()).isTrue();

        assertThatThrownBy(() -> issueService.changeStatus(p.getProjectId(), id, "CLOSED", " ", null))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("해결 내용");

        IssueResponse r = issueService.changeStatus(p.getProjectId(), id, "CLOSED", "가상 패치 적용", null);
        assertThat(r.resolvedAt()).isEqualTo(LocalDate.now());
        assertThat(r.overdue()).isFalse();
        var ev = events("ISSUE_RESOLVED");
        assertThat(ev).hasSize(1);
        assertThat(ev.get(0).get("reason")).isEqualTo("가상 패치 적용");
        assertThat(((Number) ev.get(0).get("importance")).intValue()).isEqualTo(2);

        assertThat(issueService.list(p.getProjectId(), "open")).isEmpty();
        assertThat(issueService.list(p.getProjectId(), "closed")).hasSize(1);
        assertThat(issueService.list(p.getProjectId(), "all")).hasSize(1);
    }

    @Test
    @DisplayName("재개: 사유 필수, ISSUE_REOPENED, 해결일 비움 / 등록↔대응 중은 기록 없음")
    void reopenNeedsReason() {
        Long id = create("MID", null).issueId();
        issueService.changeStatus(p.getProjectId(), id, "IN_PROGRESS", null, null);
        issueService.changeStatus(p.getProjectId(), id, "CLOSED", "해결", null);

        assertThatThrownBy(() -> issueService.changeStatus(p.getProjectId(), id, "OPEN", null, null))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("사유");
        IssueResponse r = issueService.changeStatus(p.getProjectId(), id, "IN_PROGRESS", null, "재발");
        assertThat(r.resolvedAt()).isNull();
        assertThat(events("ISSUE_REOPENED")).hasSize(1);
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM timeline_event WHERE project_id=? AND type LIKE 'ISSUE%'",
            Integer.class, p.getProjectId())).isEqualTo(3);  // 등록·해결·재개
    }

    @Test
    @DisplayName("다른 사업의 이슈 ID는 404")
    void otherProjectIssue() {
        Long id = create("MID", null).issueId();
        Project other = project(em, "가상 다른 사업", "INTERNAL", "NORMAL", "D400");
        member(em, other, pm, "PM");
        assertThatThrownBy(() -> issueService.get(other.getProjectId(), id))
            .isInstanceOf(java.util.NoSuchElementException.class);
    }
}
