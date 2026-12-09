package com.example.projtrack.history;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.history.dto.DecisionDtos;
import com.example.projtrack.history.dto.TimelineDtos;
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

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 타임라인 전체 조회 (slice-collab-work §F) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class TimelineServiceTest {

    @Autowired TimelineService timelineService;
    @Autowired DecisionService decisionService;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    Project p;

    @BeforeEach
    void setUp() {
        p = project(em, "가상 타임라인 사업", "INTERNAL", "NORMAL", "D600");
        AppUser pm = activeUser(em, "tpm", "D600");
        member(em, p, pm, "PM");
        loginAs(pm);
        em.flush();
        event("2026-10-01", "KICKOFF", "가상 사업 착수", null, 2);
        event("2026-10-15", "SCHEDULE_CHANGED", "설계 일정 변경", "협력사 50% 지연_사유", 1);
        event("2026-11-02", "STATUS_CHANGED", "카드: 상태 예정 → 진행중", null, 0);
        event("2026-11-20", "ISSUE_OPENED", "이슈 등록: 가상 장애", null, 2);
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private void event(String date, String type, String summary, String reason, int importance) {
        jdbc.update("INSERT INTO timeline_event (project_id, event_date, type, summary, reason, importance, created_by, updated_by)"
            + " VALUES (?, ?::date, ?, ?, ?, ?, 't', 't')", p.getProjectId(), date, type, summary, reason, importance);
    }

    private TimelineDtos.Page list(LocalDate from, LocalDate to, List<String> types, String q, boolean major, int page, Integer size) {
        return timelineService.list(p.getProjectId(), from, to, types, q, major, page, size);
    }

    private static List<String> types(TimelineDtos.Page page) {
        return page.items().stream().map(TimelineDtos.Item::type).toList();
    }

    @Test
    @DisplayName("기본: 최신순 전체 (중요도 0 포함), 전체 건수")
    void defaultAll() {
        var page = list(null, null, null, null, false, 0, null);
        assertThat(types(page)).containsExactly("ISSUE_OPENED", "STATUS_CHANGED", "SCHEDULE_CHANGED", "KICKOFF");
        assertThat(page.total()).isEqualTo(4);
        assertThat(page.size()).isEqualTo(50);
    }

    @Test
    @DisplayName("주요만 → 중요도 2 / 유형 여러 개 / 기간")
    void filters() {
        assertThat(types(list(null, null, null, null, true, 0, null))).containsExactly("ISSUE_OPENED", "KICKOFF");
        assertThat(types(list(null, null, List.of("KICKOFF", "SCHEDULE_CHANGED"), null, false, 0, null)))
            .containsExactly("SCHEDULE_CHANGED", "KICKOFF");
        assertThat(types(list(LocalDate.of(2026, 10, 10), LocalDate.of(2026, 11, 2), null, null, false, 0, null)))
            .containsExactly("STATUS_CHANGED", "SCHEDULE_CHANGED");
        assertThatThrownBy(() -> list(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 10, 1), null, null, false, 0, null))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("검색: 요약·사유, %·_는 글자 그대로")
    void keyword() {
        assertThat(types(list(null, null, null, "협력사", false, 0, null))).containsExactly("SCHEDULE_CHANGED");
        assertThat(types(list(null, null, null, "50%", false, 0, null))).containsExactly("SCHEDULE_CHANGED");
        assertThat(types(list(null, null, null, "_사유", false, 0, null))).containsExactly("SCHEDULE_CHANGED");
        assertThat(list(null, null, null, "가_", false, 0, null).items()).isEmpty();
        assertThat(types(list(null, null, null, "가상", false, 0, null))).containsExactly("ISSUE_OPENED", "KICKOFF");
    }

    @Test
    @DisplayName("쪽 단위: size·page, total은 전체 건수")
    void paging() {
        var p1 = list(null, null, null, null, false, 1, 3);
        assertThat(types(p1)).containsExactly("KICKOFF");
        assertThat(p1.total()).isEqualTo(4);
        assertThat(list(null, null, null, null, false, 0, 1000).size()).isEqualTo(200);
    }

    @Test
    @DisplayName("결정 이벤트에는 결정 첨부가 근거 문서로, 변경 전·후 상태가 함께 나온다")
    void decisionDocuments() {
        Long id = decisionService.create(p.getProjectId(), new DecisionDtos.Create(LocalDate.of(2026, 11, 25),
            "가상 결정", null, null, "이유", null, null, null)).decisionId();
        jdbc.update("INSERT INTO document_link (document_id, title, original_url, source, project_id, created_by, updated_by)"
            + " VALUES (900001, '가상 검토서', 'https://wiki.example.local/doc', 'URL', ?, 't', 't')", p.getProjectId());
        jdbc.update("INSERT INTO document_ref (document_id, ref_type, ref_entity_id, created_by, updated_by)"
            + " VALUES (900001, 'DECISION', ?, 't', 't')", id);

        var item = list(null, null, List.of("DECISION"), null, false, 0, null).items().get(0);
        assertThat(item.documents()).singleElement().satisfies(d -> {
            assertThat(d.title()).isEqualTo("가상 검토서");
            assertThat(d.location()).isEqualTo("https://wiki.example.local/doc");
        });
        assertThat(item.afterState()).contains("가상 결정");
        assertThat(item.refType()).isEqualTo("DECISION");
    }

    @Test
    @DisplayName("비참여자는 403")
    void forbidden() {
        loginAs(activeUser(em, "tout", "D999"));
        assertThatThrownBy(() -> list(null, null, null, null, false, 0, null)).isInstanceOf(AccessDeniedException.class);
    }
}
