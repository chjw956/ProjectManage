package com.example.projtrack.briefing;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.briefing.dto.BriefingDtos;
import com.example.projtrack.history.HistoryRecorder;
import com.example.projtrack.project.domain.Project;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 온보딩 브리핑: 모으기·권한·고정본 (slice-integration.md §C, 결정 I-3·I-4) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class BriefingServiceTest {

    @Autowired BriefingService service;
    @Autowired HistoryRecorder history;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    AppUser pm;
    AppUser member;
    AppUser outsider;
    AppUser pmo;
    Project project;

    @BeforeEach
    void setUp() {
        pm = activeUser(em, "bpm", "D770");
        member = activeUser(em, "bmem", "D771");
        outsider = activeUser(em, "bout", "D772");
        pmo = user(em, "bpmo", "D773", false, "ACTIVE", "PMO");
        project = project(em, "가상 브리핑 사업", "INTERNAL", "NORMAL", "D770");
        member(em, project, pm, "PM");
        member(em, project, member, "MEMBER");
        em.flush();
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private Long id(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    @Test
    void 결정_이슈_문서_사람을_모은다() {
        loginAs(pm);
        Long pid = project.getProjectId();
        var event = history.record(pid, "DECISION", "가상 솔루션 A 채택", null, null, "성능", "DECISION", null,
            HistoryRecorder.IMPORTANCE_MAJOR);
        history.record(pid, "SCHEDULE_CHANGED", "일반 변경", null, null, "사유", "TASK", 1L);   // 중요도 1 → 흐름에 안 나옴
        Long valid = id("INSERT INTO decision (project_id, decision_date, content, background, reason, status, event_id, created_by, updated_by)"
            + " VALUES (?, ?, '가상 솔루션 A 채택', '배경', '성능', 'VALID', ?, 'bpm', 'bpm') RETURNING decision_id",
            pid, LocalDate.now().minusDays(3), event.getEventId());
        jdbc.update("INSERT INTO decision (project_id, decision_date, content, reason, status, created_by, updated_by)"
            + " VALUES (?, ?, '폐기된 결정', '이유', 'DISCARDED', 'bpm', 'bpm')", pid, LocalDate.now());
        jdbc.update("INSERT INTO issue (project_id, title, grade, occurred_at, target_date, status, created_by, updated_by)"
            + " VALUES (?, '가상 상급 이슈', 'HIGH', ?, ?, 'OPEN', 'bpm', 'bpm')", pid, LocalDate.now().minusDays(5), LocalDate.now().minusDays(1));
        jdbc.update("INSERT INTO issue (project_id, title, grade, occurred_at, status, created_by, updated_by)"
            + " VALUES (?, '해결된 이슈', 'LOW', ?, 'CLOSED', 'bpm', 'bpm')", pid, LocalDate.now().minusDays(5));
        Long doc = id("INSERT INTO document_link (project_id, title, original_url, created_by, updated_by)"
            + " VALUES (?, '가상 검토서', 'https://intra.example/review', 'bpm', 'bpm') RETURNING document_id", pid);
        jdbc.update("INSERT INTO document_ref (document_id, ref_type, ref_entity_id, created_by, updated_by) VALUES (?, 'DECISION', ?, 'bpm', 'bpm')", doc, valid);
        jdbc.update("INSERT INTO document_ref (document_id, ref_type, ref_entity_id, created_by, updated_by) VALUES (?, 'EVENT', ?, 'bpm', 'bpm')", doc, event.getEventId());
        em.flush();

        loginAs(member);
        BriefingDtos.Briefing b = service.build(pid);

        assertThat(b.overview().name()).isEqualTo("가상 브리핑 사업");
        assertThat(b.events()).extracting(BriefingDtos.Event::summary).containsExactly("가상 솔루션 A 채택");
        assertThat(b.majorEventTotal()).isEqualTo(1);
        assertThat(b.decisions()).extracting(BriefingDtos.Decision::content).containsExactly("가상 솔루션 A 채택");
        assertThat(b.open().issues()).singleElement().satisfies(i -> assertThat(i.overdue()).isTrue());
        assertThat(b.open().evidenceMissing()).isNull();   // 사내 사업
        assertThat(b.documents()).singleElement().satisfies(d -> assertThat(d.refCount()).isEqualTo(2));
        assertThat(b.people()).extracting(BriefingDtos.Person::role).containsExactly("PM", "MEMBER");
        assertThat(b.people().get(0).recentActivity()).isEqualTo(2);   // PM이 남긴 기록 2건
    }

    @Test
    void 조회_권한이_없으면_403() {
        loginAs(outsider);
        assertThatThrownBy(() -> service.build(project.getProjectId())).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void 기밀_사업은_PMO도_열람_권한_없이는_못_본다() {
        Project secret = project(em, "가상 기밀 사업", "INTERNAL", "SECRET", "D770");
        member(em, secret, pm, "PM");
        em.flush();
        loginAs(pmo);
        assertThatThrownBy(() -> service.view(secret.getProjectId(), false)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void PM이_고정하면_고정본을_보여_주고_이후_변경_수를_센다() {
        Long pid = project.getProjectId();
        loginAs(member);
        assertThat(service.view(pid, false).showing()).isEqualTo("LIVE");
        assertThat(service.view(pid, false).canPin()).isFalse();
        assertThatThrownBy(() -> service.pin(pid, new BriefingDtos.PinRequest("메모"))).isInstanceOf(AccessDeniedException.class);

        loginAs(pm);
        var v = service.pin(pid, new BriefingDtos.PinRequest("인수인계: 협력사 미팅 먼저\n둘째 줄"));
        assertThat(v.showing()).isEqualTo("PINNED");
        assertThat(v.pinned().note()).startsWith("인수인계");
        assertThat(v.pinned().pinnedByName()).isEqualTo(pm.getDisplayName());
        assertThat(v.canPin()).isTrue();
        assertThat(jdbc.queryForObject("SELECT reason FROM timeline_event WHERE project_id = ? AND type = 'BRIEFING_PINNED'",
            String.class, pid)).isEqualTo("인수인계: 협력사 미팅 먼저");

        // 고정 뒤 바뀐 것
        jdbc.update("UPDATE project_briefing SET pinned_at = pinned_at - interval '1 minute' WHERE project_id = ?", pid);
        jdbc.update("UPDATE project SET name = '이름 바뀜' WHERE project_id = ?", pid);
        history.record(pid, "ISSUE_OPENED", "새 이슈", null, null, null, "ISSUE", 9L);
        em.flush();
        em.clear();
        var after = service.view(pid, false);
        assertThat(after.briefing().overview().name()).isEqualTo("가상 브리핑 사업");   // 고정본 그대로
        assertThat(after.changesSincePin()).isGreaterThanOrEqualTo(1);
        assertThat(service.view(pid, true).briefing().overview().name()).isEqualTo("이름 바뀜");
        assertThat(service.view(pid, true).showing()).isEqualTo("LIVE");
        assertThat(after.history()).hasSize(1);
    }

    @Test
    void 보관된_사업은_고정할_수_없다() {
        Long pid = project.getProjectId();
        jdbc.update("UPDATE project SET archived_at = now(), archived_reason = '종료' WHERE project_id = ?", pid);
        em.flush();
        em.clear();
        loginAs(pm);
        assertThatThrownBy(() -> service.pin(pid, null)).isInstanceOf(AccessDeniedException.class);
        assertThat(service.view(pid, false).canPin()).isFalse();
    }
}
