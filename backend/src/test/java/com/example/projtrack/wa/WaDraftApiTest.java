package com.example.projtrack.wa;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.wa.client.FakeWaClient;
import com.example.projtrack.wa.client.WaCardTxn;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WA 증적 기안 API (slice-wa.md WA-c1, 결정 C-26~C-34). 가짜 WA, 가상 사업·사번·가맹점·금액만.
 * 권한 필수 케이스: 참여자·소지자의 기안 거부(활성 PM만), 비참여자 목록 거부, 기밀 사업, 보관 사업.
 */
@SpringBootTest(properties = {"wa.client=fake", "wa.sync.enabled=false",
    "wa.draft.url=https://gw.example.internal/fake/budget-draft"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class WaDraftApiTest {

    @Autowired MockMvc mvc;
    @Autowired FakeWaClient fake;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    Project p;
    AppUser pm, holder, outsider;
    String card;
    Long line;

    @BeforeEach
    void setUp() throws Exception {
        fake.reset();
        p = project(em, "가상 기안 사업", "GOV", "NORMAL", "D881");
        pm = withEmp(activeUser(em, "dpm", "D881"), "VD-PM");
        holder = withEmp(activeUser(em, "dholder", "D882"), "VD-H1");
        outsider = activeUser(em, "dout", "D883");
        member(em, p, pm, "PM");
        member(em, p, holder, "MEMBER");
        card = String.format("%04d", (int) (Math.abs(System.nanoTime()) % 9000) + 1000);

        send(pm, put("/api/v1/projects/{id}/grant", p.getProjectId()),
            "{\"taskNo\":\"FAKE-DR-1\",\"agreementStart\":\"2026-01-01\",\"agreementEnd\":\"2027-12-31\",\"govAmount\":10000000,\"companyAmount\":0}")
            .andExpect(status().isOk());
        String body = send(pm, post("/api/v1/projects/{id}/grant/lines", p.getProjectId()), "{\"name\":\"가상 재료비\",\"budget\":10000000}")
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        line = Long.valueOf(body.replaceAll(".*\"lineId\":(\\d+).*", "$1"));
        send(pm, post("/api/v1/projects/{id}/wa/cards", p.getProjectId()),
            "{\"last4\":\"" + card + "\",\"holderUserId\":" + holder.getUserId() + "}").andExpect(status().isCreated());
    }

    // ---------------------------------------------------------------- 도우미

    private AppUser withEmp(AppUser u, String emp) {
        u.setEmpNo(emp + "-" + u.getUserId());
        em.flush();
        return u;
    }

    private ResultActions send(AppUser as, MockHttpServletRequestBuilder req, String body) throws Exception {
        return mvc.perform(req.with(user(as.getUsername())).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** 결재완료 거래를 넣고 비목·적요·세목까지 연결한 뒤 거래 ID */
    private Long readyTxn(String key, long amount, String summary) throws Exception {
        Long t = txn(key, amount, "결재완료");
        match(t, "{\"budgetLineId\":" + line + ",\"summary\":\"" + summary + "\",\"subItem\":\"가상 세목\"}").andExpect(status().isOk());
        return t;
    }

    private Long txn(String key, long amount, String status) throws Exception {
        fake.add(WaCardTxn.of(key + card, card, holder.getEmpNo(), holder.getDisplayName(), LocalDate.now().minusDays(2),
            "가상 상점 " + key, BigDecimal.valueOf(amount), status, "VD-DOC-" + key));
        mvc.perform(post("/api/v1/projects/{id}/wa/sync", p.getProjectId()).with(user(pm.getUsername())).with(csrf()))
            .andExpect(status().isOk());
        return jdbc.queryForObject("SELECT wa_txn_id FROM wa_transaction WHERE wa_key = ?", Long.class, key + card);
    }

    private ResultActions match(Long txnId, String body) throws Exception {
        return send(holder, put("/api/v1/projects/{id}/wa/transactions/{t}", p.getProjectId(), txnId), body);
    }

    private ResultActions preview(AppUser as, Long... ids) throws Exception {
        return send(as, post("/api/v1/projects/{id}/wa/drafts/preview", p.getProjectId()), "{\"txnIds\":" + json(ids) + "}");
    }

    private String hash(Long... ids) throws Exception {
        return preview(pm, ids).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()
            .replaceAll(".*\"previewHash\":\"([0-9a-f]+)\".*", "$1");
    }

    private ResultActions create(AppUser as, String hash, Long... ids) throws Exception {
        return send(as, post("/api/v1/projects/{id}/wa/drafts", p.getProjectId()),
            "{\"txnIds\":" + json(ids) + ",\"previewHash\":\"" + hash + "\"}");
    }

    private Long draft(Long... ids) throws Exception {
        String body = create(pm, hash(ids), ids).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return Long.valueOf(body.replaceAll(".*\"draftId\":(\\d+).*", "$1"));
    }

    private ResultActions act(String path, Long draftId, String body) throws Exception {
        return send(pm, post("/api/v1/projects/{id}/wa/drafts/{d}/" + path, p.getProjectId(), draftId), body);
    }

    private static String json(Long... ids) {
        return java.util.Arrays.toString(ids);
    }

    private String evidenceStatus(Long txnId) {
        return jdbc.queryForObject("""
            SELECT i.status FROM evidence_item i JOIN evidence_type ty ON ty.evidence_type_id = i.evidence_type_id
              JOIN wa_transaction t ON t.payment_id = i.target_id
             WHERE i.target_type = 'PAYMENT' AND ty.code = 'WA_EVIDENCE_DOC' AND t.wa_txn_id = ?
            """, String.class, txnId);
    }

    private Long draftIdOf(Long txnId) {
        return jdbc.queryForObject("SELECT draft_id FROM wa_transaction WHERE wa_txn_id = ?", Long.class, txnId);
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    // ---------------------------------------------------------------- 테스트

    @Test
    @DisplayName("미리보기 → 예약 → 직접 기안(문서 번호) → 반려 → 다시 기안. 증빙은 미제출 → 제출 → 미제출, 기록·감사 로그")
    void flow() throws Exception {
        Long a = readyTxn("A", 1_234_000, "가상 <b>시약</b> 구매");
        Long b = readyTxn("B", 5_000, "가상 부품");
        assertThat(evidenceStatus(a)).isEqualTo("MISSING");   // WA 집행 항목에 증적 결재 문서 증빙이 자동으로 (C-32)

        preview(pm, b, a).andExpect(status().isOk())
            .andExpect(jsonPath("$.txnCount").value(2))
            .andExpect(jsonPath("$.html", containsString("FAKE-DR-1")))
            .andExpect(jsonPath("$.html", containsString("1,234,000원")))
            .andExpect(jsonPath("$.html", containsString("가상 &lt;b&gt;시약&lt;/b&gt; 구매")))
            .andExpect(jsonPath("$.html", containsString("합계</b>: 1,239,000원")))
            .andExpect(jsonPath("$.warnings", hasSize(0)));
        assertThat(count("SELECT count(*) FROM wa_evidence_draft WHERE project_id = ?", p.getProjectId())).isZero();

        String h = hash(a, b);
        create(pm, h, a, b).andExpect(status().isCreated())
            .andExpect(jsonPath("$.draft.status").value("PENDING"))
            .andExpect(jsonPath("$.empNo").value(pm.getEmpNo()))
            .andExpect(jsonPath("$.originId").value("2897"))
            .andExpect(jsonPath("$.url").value("https://gw.example.internal/fake/budget-draft"))
            .andExpect(jsonPath("$.html", containsString("가상 상점 A")));
        Long d = draftIdOf(a);
        assertThat(d).isNotNull().isEqualTo(draftIdOf(b));
        assertThat(jdbc.queryForObject("SELECT body_sha256 FROM wa_evidence_draft WHERE draft_id = ?", String.class, d)).isEqualTo(h);

        // 기안이 걸린 거래는 고칠 수 없고 다시 기안할 수 없다 (C-34)
        match(a, "{\"budgetLineId\":" + line + ",\"summary\":\"바꿈\",\"subItem\":\"가상 세목\"}").andExpect(status().isBadRequest());
        create(pm, h, a).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/projects/{id}/wa/transactions", p.getProjectId()).with(user(pm.getUsername())))
            .andExpect(jsonPath("$.items[?(@.txnId == " + a + ")].draftStatus").value("PENDING"))
            .andExpect(jsonPath("$.items[?(@.txnId == " + a + ")].canEdit").value(false))
            .andExpect(jsonPath("$.items[?(@.txnId == " + a + ")].draftBlock").value(contains(containsString("이미"))));

        act("sent", d, "{\"via\":\"MANUAL\",\"docNo\":\"FAKE-GW-0001\"}").andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("DRAFTED")).andExpect(jsonPath("$.sentVia").value("MANUAL"))
            .andExpect(jsonPath("$.waDraftNo").value("FAKE-GW-0001")).andExpect(jsonPath("$.txns", hasSize(2)));
        assertThat(evidenceStatus(a)).isEqualTo("SUBMITTED");
        assertThat(count("SELECT count(*) FROM timeline_event WHERE project_id = ? AND type = 'WA_EVIDENCE_DRAFTED' AND importance = 1",
            p.getProjectId())).isEqualTo(1);
        act("sent", d, "{\"via\":\"API\"}").andExpect(status().isBadRequest());   // 이미 올라감
        act("cancel", d, "{\"reason\":\"x\"}").andExpect(status().isBadRequest()); // 올라간 기안은 취소가 아니라 반려

        act("decision", d, "{\"decision\":\"REJECTED\"}").andExpect(status().isBadRequest());   // 반려 사유 필수
        act("decision", d, "{\"decision\":\"REJECTED\",\"reason\":\"가상 증빙 보완\"}").andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED")).andExpect(jsonPath("$.canAct").value(false));
        assertThat(draftIdOf(a)).isNull();
        assertThat(evidenceStatus(a)).isEqualTo("MISSING");
        assertThat(count("SELECT count(*) FROM wa_draft_txn WHERE draft_id = ?", d)).isEqualTo(2);   // 무엇을 올렸는지는 남는다

        Long d2 = draft(a);
        act("sent", d2, "{\"via\":\"API\"}").andExpect(status().isOk()).andExpect(jsonPath("$.waDraftNo").value(nullValue()));
        act("sent", d2, "{\"via\":\"API\",\"docNo\":\"FAKE-GW-0001\"}").andExpect(status().isBadRequest());   // 번호 중복
        act("sent", d2, "{\"docNo\":\"FAKE-GW-0002\"}").andExpect(status().isOk()).andExpect(jsonPath("$.waDraftNo").value("FAKE-GW-0002"));
        act("decision", d2, "{\"decision\":\"APPROVED\"}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
        assertThat(draftIdOf(a)).isEqualTo(d2);   // 결재완료도 잠금 유지
        assertThat(evidenceStatus(a)).isEqualTo("SUBMITTED");   // 확인완료는 기존대로 PM·PMO

        mvc.perform(get("/api/v1/projects/{id}/wa/drafts", p.getProjectId()).with(user(holder.getUsername())))
            .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)))
            .andExpect(jsonPath("$[0].status").value("APPROVED")).andExpect(jsonPath("$[0].canAct").value(false))
            .andExpect(jsonPath("$[0].html").doesNotExist());
        assertThat(count("SELECT count(*) FROM audit_log WHERE project_id = ? AND action = 'WA_DRAFT'", p.getProjectId()))
            .isEqualTo(6);   // 번호만 채운 것·실패한 요청은 남기지 않는다
        assertThat(jdbc.queryForList("SELECT detail::jsonb ->> 'step' FROM audit_log WHERE project_id = ? AND action = 'WA_DRAFT' ORDER BY audit_id",
            String.class, p.getProjectId())).containsExactly("RESERVED", "SENT", "REJECTED", "RESERVED", "SENT", "APPROVED");
    }

    @Test
    @DisplayName("미리보기 뒤 내용이 바뀌거나 해시가 다르면 409 CHANGED, 예약되지 않는다")
    void changedAfterPreview() throws Exception {
        Long a = readyTxn("C", 10_000, "가상 적요");
        String h = hash(a);
        match(a, "{\"budgetLineId\":" + line + ",\"summary\":\"가상 적요 수정\",\"subItem\":\"가상 세목\"}").andExpect(status().isOk());
        create(pm, h, a).andExpect(status().isConflict()).andExpect(jsonPath("$.reason").value("CHANGED"));
        create(pm, "0".repeat(64), a).andExpect(status().isConflict());
        assertThat(draftIdOf(a)).isNull();
    }

    @Test
    @DisplayName("결재 전·세목 없는 거래는 기안할 수 없다. 다른 사업 거래는 404")
    void blocked() throws Exception {
        Long pending = txn("D", 10_000, "진행중");
        match(pending, "{\"budgetLineId\":" + line + ",\"summary\":\"가상\",\"subItem\":\"가상\"}").andExpect(status().isOk());
        preview(pm, pending).andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail", containsString("결재완료")));

        Long noSub = txn("E", 10_000, "결재완료");
        match(noSub, "{\"budgetLineId\":" + line + ",\"summary\":\"가상\"}").andExpect(status().isOk());
        preview(pm, noSub).andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail", containsString("세목")));

        Long unmatched = txn("F", 10_000, "결재완료");
        preview(pm, unmatched).andExpect(status().isNotFound());
        preview(pm).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("기안은 활성 PM만: 참여자(카드 소지자)·비참여자 403. 비참여자는 목록도 403")
    void permissions() throws Exception {
        Long a = readyTxn("G", 10_000, "가상");
        preview(holder, a).andExpect(status().isForbidden());
        create(holder, hash(a), a).andExpect(status().isForbidden());
        preview(outsider, a).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/projects/{id}/wa/drafts", p.getProjectId()).with(user(outsider.getUsername())))
            .andExpect(status().isForbidden());
        Long d = draft(a);
        send(holder, post("/api/v1/projects/{id}/wa/drafts/{d}/sent", p.getProjectId(), d), "{\"via\":\"API\"}")
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/projects/{id}/wa/drafts/{d}/html", p.getProjectId(), d).with(user(holder.getUsername())))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/projects/{id}/wa/status", p.getProjectId()).with(user(holder.getUsername())))
            .andExpect(jsonPath("$.canDraft").value(false)).andExpect(jsonPath("$.draftUrl").value(nullValue()));
        mvc.perform(get("/api/v1/projects/{id}/wa/status", p.getProjectId()).with(user(pm.getUsername())))
            .andExpect(jsonPath("$.canDraft").value(true))
            .andExpect(jsonPath("$.draftUrl").value("https://gw.example.internal/fake/budget-draft"));
    }

    @Test
    @DisplayName("취소는 사유 필수, 거래 잠금을 풀고 다시 보낼 값은 예약 상태에서만 주소를 준다")
    void cancel() throws Exception {
        Long a = readyTxn("H", 10_000, "가상");
        Long d = draft(a);
        mvc.perform(get("/api/v1/projects/{id}/wa/drafts/{d}/html", p.getProjectId(), d).with(user(pm.getUsername())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.url").isString()).andExpect(jsonPath("$.html", containsString("가상 상점 H")));
        act("cancel", d, "{}").andExpect(status().isBadRequest());
        act("cancel", d, "{\"reason\":\"그룹웨어에 올라가지 않음\"}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELED"));
        assertThat(draftIdOf(a)).isNull();
        assertThat(count("SELECT count(*) FROM timeline_event WHERE project_id = ? AND type = 'WA_EVIDENCE_CANCELED' AND importance = 0",
            p.getProjectId())).isEqualTo(1);
        mvc.perform(get("/api/v1/projects/{id}/wa/drafts/{d}/html", p.getProjectId(), d).with(user(pm.getUsername())))
            .andExpect(jsonPath("$.url").value(nullValue()));
        act("sent", d, "{\"via\":\"API\"}").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("사내 사업은 비목 없이 기안하고 사내 양식을 쓴다. 기밀 사업 403 SECRET, 보관 사업 403")
    void internalSecretArchived() throws Exception {
        jdbc.update("UPDATE project SET type = 'INTERNAL' WHERE project_id = ?", p.getProjectId());
        em.flush();
        em.clear();
        Long a = txn("I", 10_000, "결재완료");
        match(a, "{\"summary\":\"가상\",\"subItem\":\"가상\"}").andExpect(status().isOk());
        preview(pm, a).andExpect(status().isOk()).andExpect(jsonPath("$.html", not(containsString("과제번호"))));

        jdbc.update("UPDATE project SET archived_at = now(), archived_reason = 'x' WHERE project_id = ?", p.getProjectId());
        preview(pm, a).andExpect(status().isForbidden());
        jdbc.update("UPDATE project SET archived_at = NULL, archived_reason = NULL, security_level = 'SECRET' WHERE project_id = ?",
            p.getProjectId());
        preview(pm, a).andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("SECRET"));
    }
}
