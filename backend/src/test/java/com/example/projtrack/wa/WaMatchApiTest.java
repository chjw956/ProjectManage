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
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WA 법인카드 매칭·잔액 API (slice-wa.md WA-b, 결정 C-10·C-17·C-22~C-24). 가짜 WA, 가상 사업·사번·가맹점·금액만.
 * 권한 필수 케이스: 미매칭 거래의 참여자 거부, 비참여자 거부, 예산 금액 마스킹(소지자 예외), 보관 사업.
 */
@SpringBootTest(properties = {"wa.client=fake", "wa.sync.enabled=false"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class WaMatchApiTest {

    @Autowired MockMvc mvc;
    @Autowired FakeWaClient fake;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    Project p;
    AppUser pm, holder, member, outsider;
    String card;
    Long line1, line2;

    @BeforeEach
    void setUp() throws Exception {
        fake.reset();
        p = project(em, "가상 매칭 사업", "GOV", "NORMAL", "D891");
        pm = withEmp(activeUser(em, "mpm", "D891"), "VM-PM");
        holder = withEmp(activeUser(em, "mholder", "D892"), "VM-H1");
        member = withEmp(activeUser(em, "mmem", "D893"), "VM-M1");
        outsider = activeUser(em, "mout", "D894");
        member(em, p, pm, "PM");
        member(em, p, holder, "MEMBER");
        member(em, p, member, "MEMBER");
        card = String.format("%04d", (int) (Math.abs(System.nanoTime()) % 9000) + 1000);

        send(pm, put("/api/v1/projects/{id}/grant", p.getProjectId()),
            "{\"taskNo\":\"FAKE-WA-1\",\"agreementStart\":\"2026-01-01\",\"agreementEnd\":\"2027-12-31\",\"govAmount\":15000000,\"companyAmount\":0}")
            .andExpect(status().isOk());
        line1 = lineId(send(pm, post("/api/v1/projects/{id}/grant/lines", p.getProjectId()),
            "{\"name\":\"가상 재료비\",\"budget\":10000000}").andExpect(status().isCreated()));
        line2 = lineId(send(pm, post("/api/v1/projects/{id}/grant/lines", p.getProjectId()),
            "{\"name\":\"가상 활동비\",\"budget\":5000000}").andExpect(status().isCreated()));
        registerCard(p);
    }

    // ---------------------------------------------------------------- 도우미

    private AppUser withEmp(AppUser u, String emp) {
        u.setEmpNo(emp + "-" + u.getUserId());
        em.flush();
        return u;
    }

    private ResultActions send(AppUser as, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req,
                               String body) throws Exception {
        return mvc.perform(req.with(user(as.getUsername())).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static Long lineId(ResultActions r) throws Exception {
        return Long.valueOf(r.andReturn().getResponse().getContentAsString().replaceAll(".*\"lineId\":(\\d+).*", "$1"));
    }

    private void registerCard(Project project) throws Exception {
        send(pm, post("/api/v1/projects/{id}/wa/cards", project.getProjectId()),
            "{\"last4\":\"" + card + "\",\"holderUserId\":" + holder.getUserId() + "}").andExpect(status().isCreated());
    }

    /** 가짜 WA에 거래를 넣고 가져온 뒤 거래 ID를 돌려준다 */
    private Long txn(String key, long amount, String status) throws Exception {
        fake.add(WaCardTxn.of(key + card, card, holder.getEmpNo(), holder.getDisplayName(), LocalDate.now().minusDays(3),
            "가상 상점 " + key, BigDecimal.valueOf(amount), status, "VM-DOC-" + key));
        sync();
        return jdbc.queryForObject("SELECT wa_txn_id FROM wa_transaction WHERE wa_key = ?", Long.class, key + card);
    }

    private ResultActions sync() throws Exception {
        return mvc.perform(post("/api/v1/projects/{id}/wa/sync", p.getProjectId()).with(user(pm.getUsername())).with(csrf()))
            .andExpect(status().isOk());
    }

    private ResultActions match(AppUser as, Project project, Long txnId, String body) throws Exception {
        return send(as, put("/api/v1/projects/{id}/wa/transactions/{t}", project.getProjectId(), txnId), body);
    }

    private ResultActions unmatch(AppUser as, Long txnId, String body) throws Exception {
        return send(as, delete("/api/v1/projects/{id}/wa/transactions/{t}/match", p.getProjectId(), txnId), body);
    }

    private ResultActions list(AppUser as, Project project) throws Exception {
        return mvc.perform(get("/api/v1/projects/{id}/wa/transactions", project.getProjectId()).with(user(as.getUsername())));
    }

    private ResultActions grant() throws Exception {
        return mvc.perform(get("/api/v1/projects/{id}/grant", p.getProjectId()).with(user(pm.getUsername())));
    }

    private Map<String, Object> payment(Long txnId) {
        return jdbc.queryForMap("SELECT p.* FROM payment p JOIN wa_transaction t ON t.payment_id = p.payment_id WHERE t.wa_txn_id = ?",
            txnId);
    }

    private long events(String type) {
        return jdbc.queryForObject("SELECT count(*) FROM timeline_event WHERE project_id = ? AND type = ?", Long.class,
            p.getProjectId(), type);
    }

    // ---------------------------------------------------------------- 테스트

    @Test
    @DisplayName("결재완료 거래를 비목에 연결하면 WA 집행 항목이 생기고 비목 집행액에 들어간다. 매칭·적요는 중요도 0, 집행은 자동 기록")
    void matchApproved() throws Exception {
        Long t = txn("A", 2_000_000, "결재완료");
        match(holder, p, t, "{\"budgetLineId\":" + line1 + ",\"summary\":\"가상 시약 구매\",\"subItem\":\"시약\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.matched").value(true)).andExpect(jsonPath("$.stage").value("CONFIRMED"))
            .andExpect(jsonPath("$.budgetLineName").value("가상 재료비")).andExpect(jsonPath("$.paymentId").isNumber())
            .andExpect(jsonPath("$.amount").value(2000000));   // 소지자는 자기 카드 금액을 본다 (C-13)

        Map<String, Object> pay = payment(t);
        assertThat(pay.get("source")).isEqualTo("WA");
        assertThat(pay.get("executor_type")).isEqualTo("OWN");
        assertThat(pay.get("pay_type")).isEqualTo("OTHER");
        assertThat((BigDecimal) pay.get("actual_amount")).isEqualByComparingTo("2000000");
        assertThat(pay.get("budget_line_id")).isEqualTo(line1);
        assertThat(pay.get("approval_doc_no")).isEqualTo("VM-DOC-A");

        grant().andExpect(jsonPath("$.lines[0].executedMillion").value(2))
            .andExpect(jsonPath("$.lines[0].pendingMillion").value(0));
        assertThat(jdbc.queryForObject("SELECT importance FROM timeline_event WHERE project_id = ? AND type = 'WA_TXN_MATCHED'",
            Integer.class, p.getProjectId())).isZero();
        assertThat(events("WA_MEMO_SAVED")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT source FROM timeline_event WHERE project_id = ? AND type = 'PAYMENT_EXECUTED'",
            String.class, p.getProjectId())).isEqualTo("AUTO");
        // 같은 값으로 다시 보내면 기록·집행 항목이 늘지 않는다
        match(holder, p, t, "{\"budgetLineId\":" + line1 + ",\"summary\":\"가상 시약 구매\",\"subItem\":\"시약\"}")
            .andExpect(status().isOk());
        assertThat(events("WA_MEMO_SAVED") + events("WA_TXN_MATCHED")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment WHERE project_id = ?", Long.class, p.getProjectId())).isEqualTo(1);
    }

    @Test
    @DisplayName("결재 전 거래는 예정액에 들어가 예상 잔액을 줄이고, WA에서 결재완료되면 집행 항목이 생겨 확정으로 옮겨 간다")
    void pendingThenApproved() throws Exception {
        Long t = txn("B", 3_000_000, "진행중");
        match(pm, p, t, "{\"budgetLineId\":" + line1 + "}").andExpect(jsonPath("$.stage").value("PLANNED"))
            .andExpect(jsonPath("$.paymentId").doesNotExist());
        grant().andExpect(jsonPath("$.lines[0].pendingMillion").value(3))
            .andExpect(jsonPath("$.lines[0].remainingMillion").value(10))
            .andExpect(jsonPath("$.lines[0].expectedRemainingMillion").value(7))
            .andExpect(jsonPath("$.expectedRemainingMillion").value(12));
        mvc.perform(get("/api/v1/projects/{id}/budget", p.getProjectId()).with(user(pm.getUsername())))
            .andExpect(jsonPath("$.balance.pendingMillion").value(3)).andExpect(jsonPath("$.balance.pendingCount").value(1));
        mvc.perform(get("/api/v1/projects/{id}/budget", p.getProjectId()).with(user(member.getUsername())))
            .andExpect(jsonPath("$.balance.pendingMillion").value(nullValue()))
            .andExpect(jsonPath("$.balance.pendingCount").value(1));

        fake.setStatus("B" + card, "결재완료");
        sync();
        assertThat(payment(t).get("source")).isEqualTo("WA");
        grant().andExpect(jsonPath("$.lines[0].pendingMillion").value(0)).andExpect(jsonPath("$.lines[0].executedMillion").value(3));
    }

    @Test
    @DisplayName("집행 항목이 생긴 뒤 WA에서 취소되면 지우지 않고 입력 확인을 켜서 합계에서 뺀다. 사유와 함께 기록하고 PM에게 알린다. 금액이 바뀌면 집행 항목을 고친다")
    void canceledAfterPayment() throws Exception {
        Long t = txn("C", 4_000_000, "결재완료");
        match(pm, p, t, "{\"budgetLineId\":" + line2 + "}").andExpect(status().isOk());

        fake.setAmount("C" + card, 4_100_000);
        sync();
        assertThat((BigDecimal) payment(t).get("actual_amount")).isEqualByComparingTo("4100000");
        assertThat(jdbc.queryForObject("SELECT reason FROM timeline_event WHERE project_id = ? AND type = 'PAYMENT_CHANGED'",
            String.class, p.getProjectId())).isEqualTo("WA 값 변경");

        fake.setStatus("C" + card, "취소");
        sync();
        assertThat(payment(t).get("check_flag")).isEqualTo(true);
        grant().andExpect(jsonPath("$.lines[1].executedMillion").value(0)).andExpect(jsonPath("$.excludedCount").value(1));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM timeline_event WHERE project_id = ? AND type = 'PAYMENT_CHANGED' AND reason = 'WA 상태 변경'",
            Long.class, p.getProjectId())).isEqualTo(1);
        String msg = jdbc.queryForObject("SELECT message FROM notification WHERE recipient_id = ? AND type = 'WA_TXN_CHANGED'",
            String.class, pm.getUserId());
        assertThat(msg).contains("취소").doesNotContain("4100000").doesNotContain("4,100,000");
        // 한 번만 (다시 받아도 알림·기록이 늘지 않는다)
        sync();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification WHERE type = 'WA_TXN_CHANGED' AND project_id = ?",
            Long.class, p.getProjectId())).isEqualTo(1);
    }

    @Test
    @DisplayName("권한·검증: 미매칭 거래는 참여자 403·비참여자 403, 정부사업은 비목 필수·이 사업 비목만, 적요 200자. 매칭 뒤에는 참여자도 보고 고치되 금액은 가린다")
    void permissionsAndValidation() throws Exception {
        Long t = txn("D", 1_000_000, "진행중");
        match(member, p, t, "{\"budgetLineId\":" + line1 + "}").andExpect(status().isForbidden());
        match(outsider, p, t, "{\"budgetLineId\":" + line1 + "}").andExpect(status().isForbidden());
        match(pm, p, t, "{}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail", containsString("비목")));
        match(pm, p, t, "{\"budgetLineId\":999999}").andExpect(status().isBadRequest());
        match(pm, p, t, "{\"budgetLineId\":" + line1 + ",\"summary\":\"" + "가".repeat(201) + "\"}").andExpect(status().isBadRequest());
        list(member, p).andExpect(jsonPath("$.items", hasSize(0)));

        match(pm, p, t, "{\"budgetLineId\":" + line1 + "}").andExpect(status().isOk());
        list(member, p).andExpect(jsonPath("$.items", hasSize(1)))
            .andExpect(jsonPath("$.items[0].amount").value(nullValue())).andExpect(jsonPath("$.items[0].amountMasked").value(true))
            .andExpect(jsonPath("$.items[0].canEdit").value(true))
            .andExpect(jsonPath("$.needsBudgetLine").value(true)).andExpect(jsonPath("$.budgetLines", hasSize(2)));
        match(member, p, t, "{\"budgetLineId\":" + line2 + ",\"subItem\":\"가상 세목\"}").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT summary FROM timeline_event WHERE project_id = ? AND type = 'WA_TXN_MATCHED' ORDER BY event_id DESC LIMIT 1",
            String.class, p.getProjectId())).isEqualTo("가상 상점 D 거래 비목 변경: 가상 재료비 → 가상 활동비");
        list(pm, p).andExpect(jsonPath("$.subItemSuggestions[0]").value("가상 세목"));
        list(pm, p).andExpect(status().isOk());
        mvc.perform(get("/api/v1/projects/{id}/wa/transactions?match=WRONG", p.getProjectId()).with(user(pm.getUsername())))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/projects/{id}/wa/transactions?match=UNMATCHED", p.getProjectId()).with(user(pm.getUsername())))
            .andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    @DisplayName("연결 해제: 집행 항목이 있으면 사유 필수, 집행 항목을 지운다. 다른 사업에 연결된 거래는 그 사업에서 안 보이고, 풀면 다른 사업(사내, 비목 없음)에 연결할 수 있다")
    void unmatchAndMove() throws Exception {
        Project p2 = project(em, "가상 사내 카드 사업", "INTERNAL", "NORMAL", "D891");
        member(em, p2, pm, "PM");
        member(em, p2, holder, "MEMBER");
        registerCard(p2);
        Long t = txn("E", 500_000, "결재완료");

        match(pm, p, t, "{\"budgetLineId\":" + line1 + "}").andExpect(status().isOk());
        list(pm, p2).andExpect(jsonPath("$.items[*].txnId", not(hasItem(t.intValue()))));
        match(pm, p2, t, "{}").andExpect(status().isNotFound());

        unmatch(pm, t, "{}").andExpect(status().isBadRequest());
        unmatch(member, t, "{\"reason\":\"가상 오입력\"}").andExpect(status().isNoContent());   // 매칭 거래는 참여자도
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment WHERE project_id = ?", Long.class, p.getProjectId())).isZero();
        assertThat(events("PAYMENT_DELETED")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT reason FROM timeline_event WHERE project_id = ? AND type = 'WA_TXN_UNMATCHED'",
            String.class, p.getProjectId())).isEqualTo("가상 오입력");

        match(pm, p2, t, "{\"budgetLineId\":" + line1 + "}").andExpect(status().isBadRequest());
        match(pm, p2, t, "{\"summary\":\"가상 사내 경비\"}").andExpect(status().isOk())
            .andExpect(jsonPath("$.stage").value("CONFIRMED"));
        assertThat(payment(t).get("project_id")).isEqualTo(p2.getProjectId());
        assertThat(payment(t).get("budget_line_id")).isNull();
        unmatch(pm, t, "{\"reason\":\"x\"}").andExpect(status().isNotFound());   // p에는 이제 연결이 없다
    }

    @Test
    @DisplayName("WA 집행 항목은 날짜·금액·비목을 고칠 수 없고 지울 수 없다 (C-22). 이름·메모·입력 확인은 된다")
    void paymentLocked() throws Exception {
        Long t = txn("F", 2_000_000, "결재완료");
        match(pm, p, t, "{\"budgetLineId\":" + line1 + "}").andExpect(status().isOk());
        Long payId = ((Number) payment(t).get("payment_id")).longValue();
        String date = LocalDate.now().minusDays(3).toString();
        String base = "\"payType\":\"OTHER\",\"executorType\":\"OWN\",\"plannedDate\":\"" + date + "\",\"actualDate\":\"" + date
            + "\",\"actualAmount\":2000000,\"checkFlag\":false,\"budgetLineId\":" + line1;

        send(pm, put("/api/v1/projects/{id}/payments/{pid}", p.getProjectId(), payId),
            "{\"name\":\"가상 이름\"," + base + ",\"plannedAmount\":2500000,\"reason\":\"가상\"}")
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail", containsString("WA")));
        send(pm, put("/api/v1/projects/{id}/payments/{pid}", p.getProjectId(), payId),
            "{\"name\":\"가상 바뀐 이름\"," + base + ",\"plannedAmount\":2000000,\"memo\":\"가상 메모\"}")
            .andExpect(status().isOk());
        send(pm, delete("/api/v1/projects/{id}/payments/{pid}", p.getProjectId(), payId), "{\"reason\":\"가상\"}")
            .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("원화가 아닌 거래는 저장하지 않고 건수만 센다 (C-17). 보관 사업은 매칭 403")
    void currencyAndArchived() throws Exception {
        fake.add(new WaCardTxn("G" + card, null, card, holder.getEmpNo(), null, LocalDate.now().minusDays(1), "가상 해외 상점",
            new BigDecimal("12.50"), null, "USD", "결재완료", null, null, null, null));
        sync().andExpect(jsonPath("$.skippedCurrency").value(1)).andExpect(jsonPath("$.created").value(0));

        Long t = txn("H", 100_000, "결재완료");
        p.setArchivedAt(OffsetDateTime.now());
        em.flush();
        match(pm, p, t, "{\"budgetLineId\":" + line1 + "}").andExpect(status().isForbidden());
    }
}
