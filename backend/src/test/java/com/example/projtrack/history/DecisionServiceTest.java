package com.example.projtrack.history;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.history.dto.DecisionDtos;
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

/** 결정 로그 (slice-collab-work §E) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class DecisionServiceTest {

    @Autowired DecisionService decisionService;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    Project p;
    AppUser pm;
    AppUser dev;

    @BeforeEach
    void setUp() {
        p = project(em, "가상 결정 사업", "INTERNAL", "NORMAL", "D500");
        pm = activeUser(em, "dpm", "D500");
        dev = activeUser(em, "ddev", "D500");
        member(em, p, pm, "PM");
        member(em, p, dev, "MEMBER");
        loginAs(pm);
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private DecisionDtos.Create req(String content, Long replaces) {
        return new DecisionDtos.Create(LocalDate.of(2026, 11, 20), content, "가상 배경", "대안 A·B",
            "비용이 가장 낮음", null, null, replaces);
    }

    private List<Map<String, Object>> events(String type) {
        em.flush();
        return jdbc.queryForList(
            "SELECT event_id, event_date, summary, reason, importance FROM timeline_event WHERE project_id = ? AND type = ? ORDER BY event_id",
            p.getProjectId(), type);
    }

    @Test
    @DisplayName("등록: 결정자 기본값은 PM, 타임라인 DECISION(중요도 2, 결정 일자)과 1:1 연결")
    void createLinksEvent() {
        DecisionDtos.Response r = decisionService.create(p.getProjectId(), req("가상 솔루션 A 채택", null));
        assertThat(r.status()).isEqualTo("VALID");
        assertThat(r.decider()).isEqualTo(pm.getDisplayName());

        var ev = events("DECISION");
        assertThat(ev).hasSize(1);
        assertThat(ev.get(0).get("summary")).isEqualTo("가상 솔루션 A 채택");
        assertThat(ev.get(0).get("reason")).isEqualTo("비용이 가장 낮음");
        assertThat(((Number) ev.get(0).get("importance")).intValue()).isEqualTo(2);
        assertThat(ev.get(0).get("event_date").toString()).isEqualTo("2026-11-20");
        assertThat(r.eventId()).isEqualTo(((Number) ev.get(0).get("event_id")).longValue());
    }

    @Test
    @DisplayName("선택 이유는 필수 (원칙 2)")
    void reasonRequired() {
        // 컨트롤러 @NotBlank가 먼저 막지만, 서비스도 이유 없는 결정을 저장하지 않는다
        assertThatThrownBy(() -> decisionService.create(p.getProjectId(),
            new DecisionDtos.Create(null, "내용", null, null, " ", null, null, null)))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("선택 이유");
        assertThat(events("DECISION")).isEmpty();
    }

    @Test
    @DisplayName("참여자·PMO는 등록·폐기 불가 (활성 PM만)")
    void onlyActivePm() {
        loginAs(dev);
        assertThatThrownBy(() -> decisionService.create(p.getProjectId(), req("참여자 결정", null)))
            .isInstanceOf(AccessDeniedException.class);

        AppUser pmo = user(em, "dpmo", "D999", false, "ACTIVE", "PMO");
        loginAs(pmo);
        assertThatThrownBy(() -> decisionService.create(p.getProjectId(), req("PMO 결정", null)))
            .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("변경: 새 결정 등록, 이전 결정은 CHANGED + 후속 연결, 양방향 링크")
    void replaceChains() {
        Long oldId = decisionService.create(p.getProjectId(), req("가상 솔루션 A 채택", null)).decisionId();
        DecisionDtos.Response nu = decisionService.create(p.getProjectId(), req("가상 솔루션 B로 변경", oldId));

        assertThat(nu.predecessor().decisionId()).isEqualTo(oldId);
        DecisionDtos.Response old = decisionService.get(p.getProjectId(), oldId);
        assertThat(old.status()).isEqualTo("CHANGED");
        assertThat(old.successor().decisionId()).isEqualTo(nu.decisionId());
        assertThat(events("DECISION")).extracting(e -> e.get("summary"))
            .containsExactly("가상 솔루션 A 채택", "결정 변경: 가상 솔루션 B로 변경");

        assertThat(decisionService.list(p.getProjectId(), true)).extracting(DecisionDtos.Response::decisionId)
            .containsExactly(nu.decisionId());
        assertThat(decisionService.list(p.getProjectId(), false)).hasSize(2);

        assertThatThrownBy(() -> decisionService.create(p.getProjectId(), req("또 변경", oldId)))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("유효한 결정만");
    }

    @Test
    @DisplayName("폐기: 사유 필수, DECISION_DISCARDED, 다시 폐기는 400")
    void discard() {
        Long id = decisionService.create(p.getProjectId(), req("가상 정책 도입", null)).decisionId();
        assertThatThrownBy(() -> decisionService.discard(p.getProjectId(), id, " "))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("사유");

        DecisionDtos.Response r = decisionService.discard(p.getProjectId(), id, "가상 정책 철회");
        assertThat(r.status()).isEqualTo("DISCARDED");
        assertThat(r.discardedReason()).isEqualTo("가상 정책 철회");
        assertThat(events("DECISION_DISCARDED")).hasSize(1);
        assertThatThrownBy(() -> decisionService.discard(p.getProjectId(), id, "다시"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("결정자는 그 사업의 활성 참여자만, 조회는 참여자도 가능")
    void deciderMustParticipate() {
        AppUser outsider = activeUser(em, "dout", "D999");
        assertThatThrownBy(() -> decisionService.create(p.getProjectId(),
            new DecisionDtos.Create(null, "내용", null, null, "이유", outsider.getUserId(), null, null)))
            .isInstanceOf(IllegalArgumentException.class);

        decisionService.create(p.getProjectId(),
            new DecisionDtos.Create(null, "참여자가 결정", null, null, "이유", dev.getUserId(), "개발팀", null));
        loginAs(dev);
        var list = decisionService.list(p.getProjectId(), false);
        assertThat(list).singleElement().satisfies(d -> {
            assertThat(d.decider()).isEqualTo(dev.getDisplayName());
            assertThat(d.impact()).isEqualTo("개발팀");
        });
    }
}
