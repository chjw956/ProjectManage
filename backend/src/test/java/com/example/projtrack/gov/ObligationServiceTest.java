package com.example.projtrack.gov;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.gov.dto.GovDtos;
import com.example.projtrack.gov.dto.ObligationDtos;
import com.example.projtrack.project.ProjectService;
import com.example.projtrack.project.domain.Project;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 정부사업 의무 일정 (slice-evidence.md §A·§B, 결정 V-4·V-5) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class ObligationServiceTest {

    @Autowired ObligationService obligations;
    @Autowired ObligationReminderService reminders;
    @Autowired GovGrantService grants;
    @Autowired ProjectService projects;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;
    @PersistenceContext EntityManager em;

    Project p;
    AppUser pm;
    AppUser dev;
    AppUser pmo;
    LocalDate today;

    @BeforeEach
    void setUp() {
        today = LocalDate.now(clock);
        p = project(em, "가상 의무 과제", "GOV", "NORMAL", "D720");
        pm = activeUser(em, "opm", "D720");
        dev = activeUser(em, "odev", "D720");
        pmo = user(em, "opmo", "D999", false, "ACTIVE", "PMO");
        member(em, p, pm, "PM");
        member(em, p, dev, "MEMBER");
        loginAs(pm);
        grants.saveGrant(p.getProjectId(), new GovDtos.GrantRequest("FAKE-OB", "가상기관", today.minusMonths(6),
            today.plusMonths(6), BigDecimal.ONE, BigDecimal.ONE, null));
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private ObligationDtos.Item create(String title, LocalDate deadline) {
        return obligations.create(p.getProjectId(), new ObligationDtos.Request("REPORT", title, deadline, null, null));
    }

    private List<Map<String, Object>> events(String type) {
        em.flush();
        return jdbc.queryForList("SELECT summary, reason, importance FROM timeline_event WHERE project_id = ? AND type = ? ORDER BY event_id",
            p.getProjectId(), type);
    }

    private List<Map<String, Object>> notifications(AppUser u) {
        em.flush();
        return jdbc.queryForList("SELECT message FROM notification WHERE recipient_id = ? AND type = 'OBLIGATION_DUE' ORDER BY notification_id",
            u.getUserId());
    }

    // =========================================================================
    // 조회·권한
    // =========================================================================

    @Test
    @DisplayName("상태·D-day는 계산: 완료 / 기한 당일 대기 / 지난 기한 초과. 등록은 기록 없음")
    void computedStatus() {
        create("오늘 기한", today);
        create("어제 기한", today.minusDays(1));
        ObligationDtos.Item d = create("완료할 일정", today.plusDays(5));
        obligations.complete(p.getProjectId(), d.obligationId(), null);

        var items = obligations.list(p.getProjectId()).items();

        assertThat(items).extracting(ObligationDtos.Item::title, ObligationDtos.Item::status, ObligationDtos.Item::dDay)
            .containsExactly(
                org.assertj.core.groups.Tuple.tuple("어제 기한", "OVERDUE", 1L),
                org.assertj.core.groups.Tuple.tuple("오늘 기한", "PENDING", 0L),
                org.assertj.core.groups.Tuple.tuple("완료할 일정", "DONE", -5L));
        assertThat(events("OBLIGATION_CHANGED")).isEmpty();
    }

    @Test
    @DisplayName("정부사업이 아니면 404, 협약이 없으면 등록 400")
    void govOnly() {
        Project internal = project(em, "가상 사내", "INTERNAL", "NORMAL", "D720");
        member(em, internal, pm, "PM");
        assertThatThrownBy(() -> obligations.list(internal.getProjectId())).isInstanceOf(NoSuchElementException.class);

        Project noGrant = project(em, "가상 협약 없는 과제", "GOV", "NORMAL", "D720");
        member(em, noGrant, pm, "PM");
        assertThat(obligations.list(noGrant.getProjectId()).hasGrant()).isFalse();
        assertThatThrownBy(() -> obligations.create(noGrant.getProjectId(),
            new ObligationDtos.Request("REPORT", "x", today, null, null))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("쓰기는 활성 PM만: 참여자·PMO 403, 조회는 가능")
    void pmOnly() {
        ObligationDtos.Item o = create("가상 보고", today.plusDays(30));
        loginAs(dev);
        assertThat(obligations.list(p.getProjectId()).canEdit()).isFalse();
        assertThatThrownBy(() -> obligations.complete(p.getProjectId(), o.obligationId(), null))
            .isInstanceOf(AccessDeniedException.class);
        loginAs(pmo);
        assertThat(obligations.list(p.getProjectId()).items()).hasSize(1);
        assertThatThrownBy(() -> create("PMO 등록", today)).isInstanceOf(AccessDeniedException.class);
    }

    // =========================================================================
    // 이력
    // =========================================================================

    @Test
    @DisplayName("기한 변경은 사유 필수 OBLIGATION_CHANGED, 명칭·메모만 바꾸면 기록 없음")
    void deadlineChange() {
        ObligationDtos.Item o = create("가상 중간보고", today.plusDays(20));

        obligations.update(p.getProjectId(), o.obligationId(),
            new ObligationDtos.Request("REPORT", "가상 1차 중간보고", today.plusDays(20), "메모", null));
        assertThat(events("OBLIGATION_CHANGED")).isEmpty();

        assertThatThrownBy(() -> obligations.update(p.getProjectId(), o.obligationId(),
            new ObligationDtos.Request("REPORT", "가상 1차 중간보고", today.plusDays(50), null, " ")))
            .isInstanceOf(IllegalArgumentException.class);
        obligations.update(p.getProjectId(), o.obligationId(),
            new ObligationDtos.Request("REPORT", "가상 1차 중간보고", today.plusDays(50), null, "전담기관 기한 연장 공문"));

        var ev = events("OBLIGATION_CHANGED");
        assertThat(ev).hasSize(1);
        assertThat((String) ev.get(0).get("summary"))
            .isEqualTo("가상 1차 중간보고: 기한 " + today.plusDays(20) + " → " + today.plusDays(50));
    }

    @Test
    @DisplayName("완료는 사유 없이 OBLIGATION_DONE(중요도 2), 완료 취소는 사유 필수, 미래 완료일·잘못된 링크는 400")
    void completeAndReopen() {
        ObligationDtos.Item o = create("가상 정산", today.plusDays(3));

        assertThatThrownBy(() -> obligations.complete(p.getProjectId(), o.obligationId(),
            new ObligationDtos.CompleteRequest(today.plusDays(1), null))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> obligations.complete(p.getProjectId(), o.obligationId(),
            new ObligationDtos.CompleteRequest(null, "ftp://x"))).isInstanceOf(IllegalArgumentException.class);

        var done = obligations.complete(p.getProjectId(), o.obligationId(),
            new ObligationDtos.CompleteRequest(null, "https://gw.example.internal/fake/1"));
        assertThat(done.status()).isEqualTo("DONE");
        assertThat(done.doneDate()).isEqualTo(today);
        var ev = events("OBLIGATION_DONE");
        assertThat(ev).hasSize(1);
        assertThat(ev.get(0).get("summary")).isEqualTo("가상 정산 제출 완료");
        assertThat(((Number) ev.get(0).get("importance")).intValue()).isEqualTo(2);

        assertThatThrownBy(() -> obligations.reopen(p.getProjectId(), o.obligationId(), null))
            .isInstanceOf(IllegalArgumentException.class);
        var reopened = obligations.reopen(p.getProjectId(), o.obligationId(), "제출본 반려");
        assertThat(reopened.status()).isEqualTo("PENDING");
        assertThat(reopened.submissionUrl()).isNull();
        assertThat((String) events("OBLIGATION_CHANGED").get(0).get("summary")).isEqualTo("가상 정산: 완료 취소");
    }

    @Test
    @DisplayName("삭제는 사유 필수 OBLIGATION_DELETED")
    void delete() {
        ObligationDtos.Item o = create("가상 삭제", today);
        assertThatThrownBy(() -> obligations.delete(p.getProjectId(), o.obligationId(), "")).isInstanceOf(IllegalArgumentException.class);
        obligations.delete(p.getProjectId(), o.obligationId(), "중복 등록");
        assertThat(events("OBLIGATION_DELETED")).hasSize(1);
        assertThat(obligations.list(p.getProjectId()).items()).isEmpty();
    }

    // =========================================================================
    // 연동
    // =========================================================================

    @Test
    @DisplayName("기한 초과 1건 이상 → 상태 신호 위험, 대시보드에 가장 가까운 미완료 일정")
    void statusSignalAndDashboard() {
        create("가상 초과 보고", today.minusDays(2));
        create("가상 다음 보고", today.plusDays(10));
        em.flush();

        var home = projects.getHome(p.getProjectId());
        assertThat(home.statusSignal().status()).isEqualTo("DANGER");
        assertThat(home.statusSignal().reasons()).contains("정부사업 의무 기한 초과 1건");

        var card = projects.listProjectSummaries().stream()
            .filter(s -> s.project().getProjectId().equals(p.getProjectId())).findFirst().orElseThrow();
        assertThat(card.nextObligation().getTitle()).isEqualTo("가상 초과 보고");
    }

    @Test
    @DisplayName("전체 캘린더: 볼 수 있는 정부사업만, 기간 필터, 사업명 포함")
    void calendar() {
        create("가상 범위 안", today.plusDays(3));
        create("가상 범위 밖", today.plusDays(100));
        Project hidden = project(em, "가상 안 보이는 과제", "GOV", "NORMAL", "D888");
        AppUser other = activeUser(em, "ohid", "D888");
        member(em, hidden, other, "PM");
        loginAs(other);
        grants.saveGrant(hidden.getProjectId(), new GovDtos.GrantRequest(null, null, null, null, null, null, null));
        obligations.create(hidden.getProjectId(), new ObligationDtos.Request("REPORT", "남의 보고", today.plusDays(3), null, null));
        loginAs(pm);

        var items = obligations.calendar(today, today.plusDays(30));

        assertThat(items).extracting(ObligationDtos.Item::title).contains("가상 범위 안").doesNotContain("가상 범위 밖", "남의 보고");
        assertThat(items.stream().filter(i -> i.title().equals("가상 범위 안")).findFirst().orElseThrow().projectName())
            .isEqualTo("가상 의무 과제");
        assertThatThrownBy(() -> obligations.calendar(today, today.minusDays(1))).isInstanceOf(IllegalArgumentException.class);
    }

    // =========================================================================
    // 마감 알림
    // =========================================================================

    @Nested
    @DisplayName("마감 알림 (V-4)")
    class Reminder {

        @Test
        @DisplayName("D-14에 활성 PM에게만 한 번. 같은 날 다시 돌려도 중복 없음")
        void onceToPm() {
            create("가상 2주 전 보고", today.plusDays(14));

            reminders.remind(today);
            reminders.remind(today);

            assertThat(notifications(pm)).extracting(m -> (String) m.get("message"))
                .singleElement().asString().contains("D-14", "가상 2주 전 보고", "가상 의무 과제");
            assertThat(notifications(dev)).isEmpty();
            assertThat(notifications(pmo)).isEmpty();
        }

        @Test
        @DisplayName("놓친 날(D-12)은 14일 알림 하나만, D-7이 되면 7일 알림")
        void catchUp() {
            ObligationDtos.Item o = create("가상 놓친 보고", today.plusDays(12));

            reminders.remind(today);
            reminders.remind(today.plusDays(1));
            reminders.remind(today.plusDays(5));

            assertThat(notifications(pm)).extracting(m -> (String) m.get("message"))
                .satisfiesExactly(m -> assertThat(m).contains("D-12"), m -> assertThat(m).contains("D-7"));
            assertThat(jdbc.queryForList("SELECT days_before FROM obligation_reminder WHERE obligation_id = ? ORDER BY days_before",
                Integer.class, o.obligationId())).containsExactly(7, 14);
        }

        @Test
        @DisplayName("완료된 일정은 알림 없음, 기한을 바꾸면 보낸 기록을 지워 새 기한 기준으로 다시 보낸다")
        void doneAndDeadlineChange() {
            ObligationDtos.Item done = create("가상 완료 보고", today.plusDays(7));
            obligations.complete(p.getProjectId(), done.obligationId(), null);
            ObligationDtos.Item moved = create("가상 연기 보고", today.plusDays(7));
            reminders.remind(today);
            assertThat(notifications(pm)).hasSize(1);

            obligations.update(p.getProjectId(), moved.obligationId(),
                new ObligationDtos.Request("REPORT", "가상 연기 보고", today.plusDays(30), null, "기한 연장"));
            reminders.remind(today);

            assertThat(notifications(pm)).hasSize(2);
            assertThat((String) notifications(pm).get(1).get("message")).contains("D-30");
        }
    }
}
