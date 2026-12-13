package com.example.projtrack.integration;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.project.domain.Project;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 연동 API: 인증·scope·권한 범위·기밀 제외·금액 제외·재전송 안전 (slice-integration.md §A·§B·§D, I-2·I-5·I-6·I-7) */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
@TestPropertySource(properties = {
    "integration.web-base-url=https://projtrack.example/",
    "integration.clients[0].id=hub",
    "integration.clients[0].token-sha256=96640a823e2914359e3a40f1bcef85d919f206079e49692f103e22a2366c4a4a",
    "integration.clients[0].scopes=read,write-events,write-weekly",
    "integration.clients[1].id=reader",
    "integration.clients[1].token-sha256=587163da0a338c8828e7cbffe1c96c346a4a6d485fba3baddc05724ead05e47e",
    "integration.clients[1].scopes=read",
})
class IntegrationApiTest {

    static final String HUB = "Bearer fake-hub-token-for-tests";
    static final String READER = "Bearer fake-reader-token-for-tests";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    AppUser pm;
    AppUser outsider;
    AppUser pmo;
    AppUser retired;
    Project normal;
    Project secret;

    @BeforeEach
    void setUp() {
        pm = activeUser(em, "ipm", "D780");
        outsider = activeUser(em, "iout", "D781");
        pmo = user(em, "ipmo", "D782", false, "ACTIVE", "PMO");
        retired = user(em, "iret", "D780", false, "RETIRED");
        normal = project(em, "가상 연동 사업", "INTERNAL", "NORMAL", "D780");
        secret = project(em, "가상 기밀 연동 사업", "INTERNAL", "SECRET", "D780");
        member(em, normal, pm, "PM");
        member(em, secret, pm, "PM");
        em.flush();
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, String token, String user) {
        if (token != null) b.header("Authorization", token);
        if (user != null) b.header(IntegrationAuthFilter.USER_HEADER, user);
        return b;
    }

    // ---- 인증 ----

    @Test
    @DisplayName("토큰 없음·틀림 → 401, 요청 사용자 없음 → 400, 퇴사자 → 403")
    void auth() throws Exception {
        mvc.perform(get("/api/integration/v1/projects").header(IntegrationAuthFilter.USER_HEADER, pm.getUsername()))
            .andExpect(status().isUnauthorized()).andExpect(header().string("WWW-Authenticate", "Bearer"));
        mvc.perform(as(get("/api/integration/v1/projects"), "Bearer wrong", pm.getUsername())).andExpect(status().isUnauthorized());
        mvc.perform(as(get("/api/integration/v1/projects"), HUB, null)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/integration/v1/projects"), HUB, retired.getUsername())).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/integration/v1/projects"), HUB, "nobody")).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("일반 로그인·X-Dev-User로는 연동 경로에 들어올 수 없다")
    void noOtherAuth() throws Exception {
        mvc.perform(get("/api/integration/v1/projects").header("X-Dev-User", pm.getUsername())
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user(pm.getUsername())))
            .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("read만 가진 클라이언트는 등록 403")
    void scope() throws Exception {
        mvc.perform(as(post("/api/integration/v1/projects/" + normal.getProjectId() + "/events/meeting"), READER, pm.getUsername())
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"가상 회의\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(as(delete("/api/integration/v1/projects/" + normal.getProjectId()), HUB, pm.getUsername()))
            .andExpect(status().isForbidden());
    }

    // ---- 조회 범위 ----

    @Test
    @DisplayName("목록은 요청 사용자가 볼 수 있는 사업만, 기밀은 참여자여도 뺀다 (I-6), 화면 링크 포함")
    void projectsScope() throws Exception {
        mvc.perform(as(get("/api/integration/v1/projects"), READER, pm.getUsername()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[*].name", hasItem("가상 연동 사업")))
            .andExpect(jsonPath("$[*].name", not(hasItem("가상 기밀 연동 사업"))))
            .andExpect(jsonPath("$[?(@.name == '가상 연동 사업')].url",
                contains("https://projtrack.example/projects/" + normal.getProjectId())));
        mvc.perform(as(get("/api/integration/v1/projects"), READER, outsider.getUsername()))
            .andExpect(jsonPath("$[*].name", not(hasItem("가상 연동 사업"))));
        mvc.perform(as(get("/api/integration/v1/projects/" + secret.getProjectId()), READER, pm.getUsername()))
            .andExpect(status().isNotFound());
        mvc.perform(as(get("/api/integration/v1/projects/" + normal.getProjectId() + "/briefing"), READER, outsider.getUsername()))
            .andExpect(status().isForbidden());
        mvc.perform(as(get("/api/integration/v1/projects/" + normal.getProjectId() + "/briefing"), READER, pm.getUsername()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.overview.name").value("가상 연동 사업"))
            .andExpect(jsonPath("$.url").value("https://projtrack.example/projects/" + normal.getProjectId() + "/briefing"));
    }

    @Test
    @DisplayName("PMO가 연동으로 비참여 사업을 보면 감사 로그에 via가 남는다")
    void auditVia() throws Exception {
        mvc.perform(as(get("/api/integration/v1/projects/" + normal.getProjectId() + "/decisions"), READER, pmo.getUsername()))
            .andExpect(status().isOk());
        String detail = jdbc.queryForObject("SELECT detail::text FROM audit_log WHERE actor_user_id = ? AND project_id = ?",
            String.class, pmo.getUserId(), normal.getProjectId());
        assertThat(detail).contains("\"via\"").contains("reader");
    }

    @Test
    @DisplayName("타임라인의 예산 이벤트 금액은 PM에게도 지운다 (I-5), 집행률은 준다")
    void noAmounts() throws Exception {
        jdbc.update("INSERT INTO timeline_event (project_id, event_date, type, summary, source, importance, after_state, ref_type, ref_entity_id, created_by, updated_by)"
            + " VALUES (?, ?, 'PAYMENT_EXECUTED', '가상 선금 집행', 'MANUAL', 1, '{\"actualAmount\": 1000000, \"actualDate\": \"2026-12-01\"}'::jsonb, 'PAYMENT', 1, 'ipm', 'ipm')",
            normal.getProjectId(), LocalDate.now());
        mvc.perform(as(get("/api/integration/v1/projects/" + normal.getProjectId() + "/timeline"), READER, pm.getUsername()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].afterState", not(containsString("actualAmount"))))
            .andExpect(jsonPath("$.data.items[0].afterState", containsString("actualDate")));
        mvc.perform(as(get("/api/integration/v1/projects/" + normal.getProjectId() + "/budget-rate"), READER, pm.getUsername()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalCount").value(0))
            .andExpect(jsonPath("$.plannedMillion").doesNotExist());
    }

    // ---- 등록 ----

    @Test
    @DisplayName("회의록 등록: 출처 AUTO·작성자 = 요청 사용자, 링크 첨부, 같은 외부 ID는 한 번만")
    void meeting() throws Exception {
        String url = "/api/integration/v1/projects/" + normal.getProjectId() + "/events/meeting";
        String body = "{\"externalId\":\"mtg-001\",\"date\":\"" + LocalDate.now().minusDays(1)
            + "\",\"title\":\"가상 착수 회의\",\"summary\":\"범위 확정\",\"url\":\"https://intra.example/minutes/1\"}";
        mvc.perform(as(post(url), HUB, pm.getUsername()).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.created").value(true));
        mvc.perform(as(post(url), HUB, pm.getUsername()).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk()).andExpect(jsonPath("$.created").value(false));

        var row = jdbc.queryForMap("SELECT source, author, importance, summary, reason, event_date FROM timeline_event"
            + " WHERE project_id = ? AND type = 'MEETING'", normal.getProjectId());
        assertThat(row.get("source")).isEqualTo("AUTO");
        assertThat(row.get("author")).isEqualTo(pm.getUsername());
        assertThat(((Number) row.get("importance")).intValue()).isEqualTo(1);
        assertThat(row.get("summary")).isEqualTo("회의: 가상 착수 회의");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM document_ref r JOIN timeline_event e ON e.event_id = r.ref_entity_id"
            + " WHERE r.ref_type = 'EVENT' AND e.type = 'MEETING' AND e.project_id = ?", Long.class, normal.getProjectId())).isEqualTo(1);
    }

    @Test
    @DisplayName("등록: 쓰기 권한 없는 사용자 403, 미래 날짜·잘못된 링크 400")
    void meetingRejects() throws Exception {
        String url = "/api/integration/v1/projects/" + normal.getProjectId() + "/events/meeting";
        mvc.perform(as(post(url), HUB, outsider.getUsername()).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"가상\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(as(post(url), HUB, pmo.getUsername()).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"가상\"}"))
            .andExpect(status().isForbidden());   // PMO는 업무 내용 쓰기 없음 (D-2)
        mvc.perform(as(post(url), HUB, pm.getUsername()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"가상\",\"date\":\"" + LocalDate.now().plusDays(1) + "\"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(as(post(url), HUB, pm.getUsername()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"가상\",\"url\":\"file:///etc/passwd\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("결재 완료: 집행 항목의 비어 있는 결재 문서 번호·링크를 채운다")
    void approval() throws Exception {
        Long paymentId = jdbc.queryForObject("INSERT INTO payment (project_id, name, pay_type, planned_date, created_by, updated_by)"
            + " VALUES (?, '가상 선금', 'ADVANCE', ?, 'ipm', 'ipm') RETURNING payment_id", Long.class, normal.getProjectId(), LocalDate.now());
        mvc.perform(as(post("/api/integration/v1/projects/" + normal.getProjectId() + "/events/approval"), HUB, pm.getUsername())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"externalId\":\"gw-9\",\"docNo\":\"FAKE-2026-001\",\"title\":\"가상 선금 지급\",\"url\":\"https://gw.example/doc/9\",\"paymentId\":" + paymentId + "}"))
            .andExpect(status().isCreated());
        em.flush();
        assertThat(jdbc.queryForObject("SELECT approval_doc_no FROM payment WHERE payment_id = ?", String.class, paymentId))
            .isEqualTo("FAKE-2026-001");
        assertThat(jdbc.queryForObject("SELECT summary FROM timeline_event WHERE type = 'APPROVAL_DONE' AND project_id = ?",
            String.class, normal.getProjectId())).isEqualTo("결재 완료: 가상 선금 지급 (FAKE-2026-001)");
    }

    @Test
    @DisplayName("관리자 콘솔 연동 탭: SYS_ADMIN만, 토큰 해시는 내보내지 않는다")
    void adminClients() throws Exception {
        AppUser admin = user(em, "iadm", "D783", false, "ACTIVE", "SYS_ADMIN");
        em.flush();
        mvc.perform(get("/api/v1/admin/integration-clients")
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user(admin.getUsername())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").value("hub"))
            .andExpect(jsonPath("$[0].tokenConfigured").value(true))
            .andExpect(content().string(not(containsString("96640a82"))));
        mvc.perform(get("/api/v1/admin/integration-clients")
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user(pmo.getUsername())))
            .andExpect(status().isForbidden());
    }
}
