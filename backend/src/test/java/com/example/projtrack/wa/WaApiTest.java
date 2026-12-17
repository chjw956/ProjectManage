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

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WA 법인카드 수집 API (slice-wa.md WA-a, 결정 C-2·C-3·C-9·C-13). 가짜 WA, 가상 사업·사번·가맹점·금액만.
 * 권한 필수 케이스: 비참여자·참여자 쓰기 거부, 기밀 사업, 예산 금액(소지자 예외).
 */
@SpringBootTest(properties = {"wa.client=fake", "wa.sync.enabled=false"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class WaApiTest {

    @Autowired MockMvc mvc;
    @Autowired FakeWaClient fake;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    Project p;
    AppUser pm, holder, member, outsider;
    String card;

    @BeforeEach
    void setUp() {
        fake.reset();
        p = project(em, "가상 카드 사업", "GOV", "NORMAL", "D881");
        pm = withEmp(activeUser(em, "wpm", "D881"), "VW-PM");
        holder = withEmp(activeUser(em, "wholder", "D882"), "VW-H1");
        member = withEmp(activeUser(em, "wmem", "D883"), "VW-M1");
        outsider = activeUser(em, "wout", "D884");
        member(em, p, pm, "PM");
        member(em, p, holder, "MEMBER");
        member(em, p, member, "MEMBER");
        card = uniqueLast4();
    }

    private AppUser withEmp(AppUser u, String emp) {
        u.setEmpNo(emp + "-" + u.getUserId());
        em.flush();
        return u;
    }

    /** 다른 테스트 데이터와 겹치지 않는 뒤 4자리 */
    private String uniqueLast4() {
        return String.format("%04d", (int) (Math.abs(System.nanoTime()) % 9000) + 1000);
    }

    private WaCardTxn txn(String key, String last4, AppUser who, String merchant, long amount, String status) {
        return WaCardTxn.of(key, last4, who == null ? null : who.getEmpNo(), who == null ? null : who.getDisplayName(),
            LocalDate.now().minusDays(2), merchant, BigDecimal.valueOf(amount), status, "VW-DOC-" + key);
    }

    private ResultActions register(AppUser as, Project project, String body) throws Exception {
        return mvc.perform(post("/api/v1/projects/{id}/wa/cards", project.getProjectId())
            .with(user(as.getUsername())).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private Long registerHolderCard() throws Exception {
        String json = register(pm, p, "{\"last4\":\"" + card + "\",\"holderUserId\":" + holder.getUserId() + ",\"alias\":\"가상 장비용\"}")
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return Long.valueOf(json.replaceAll(".*\"cardId\":(\\d+).*", "$1"));
    }

    private ResultActions sync(AppUser as) throws Exception {
        return mvc.perform(post("/api/v1/projects/{id}/wa/sync", p.getProjectId()).with(user(as.getUsername())).with(csrf()));
    }

    private ResultActions txns(AppUser as) throws Exception {
        return mvc.perform(get("/api/v1/projects/{id}/wa/transactions", p.getProjectId()).with(user(as.getUsername())));
    }

    @Test
    @DisplayName("PM은 소지자 카드를 등록하고 타임라인 WA_CARD_CHANGED가 남는다. 참여자·비참여자는 등록할 수 없다")
    void registerCard() throws Exception {
        registerHolderCard();
        mvc.perform(get("/api/v1/projects/{id}/wa/cards", p.getProjectId()).with(user(member.getUsername())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].label").value(card + " · wholder · 가상 장비용"))
            .andExpect(jsonPath("$[0].active").value(true));
        assertThat(jdbc.queryForObject("SELECT summary FROM timeline_event WHERE project_id = ? AND type = 'WA_CARD_CHANGED'",
            String.class, p.getProjectId())).isEqualTo("법인카드 등록: " + card + " · wholder · 가상 장비용");

        register(member, p, "{\"last4\":\"1111\",\"holderName\":\"가상 공용\"}").andExpect(status().isForbidden());
        register(outsider, p, "{\"last4\":\"1111\",\"holderName\":\"가상 공용\"}").andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("등록 검증: 뒤 4자리 형식, 참여자가 아닌 소지자, 같은 소지자 중복, 공용 카드 이름. 다른 소지자면 같은 뒤 4자리도 된다")
    void registerValidation() throws Exception {
        register(pm, p, "{\"last4\":\"12a4\",\"holderName\":\"가상 공용\"}").andExpect(status().isBadRequest());
        register(pm, p, "{\"last4\":\"" + card + "\",\"holderUserId\":" + outsider.getUserId() + "}")
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail", containsString("참여자")));
        register(pm, p, "{\"last4\":\"" + card + "\"}").andExpect(status().isBadRequest());
        registerHolderCard();
        register(pm, p, "{\"last4\":\"" + card + "\",\"holderUserId\":" + holder.getUserId() + "}")
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail", containsString("이미 등록된 카드")));
        register(pm, p, "{\"last4\":\"" + card + "\",\"holderUserId\":" + member.getUserId() + "}")
            .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("해제는 사유 필수, 사유와 함께 기록된다. 다시 사용할 수 있다")
    void deactivate() throws Exception {
        Long id = registerHolderCard();
        mvc.perform(patch("/api/v1/projects/{id}/wa/cards/{c}", p.getProjectId(), id).with(user(pm.getUsername())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
            .andExpect(status().isBadRequest());
        mvc.perform(patch("/api/v1/projects/{id}/wa/cards/{c}", p.getProjectId(), id).with(user(pm.getUsername())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false,\"reason\":\"가상 카드 분실\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        assertThat(jdbc.queryForObject("SELECT reason FROM timeline_event WHERE project_id = ? AND summary LIKE '법인카드 해제%'",
            String.class, p.getProjectId())).isEqualTo("가상 카드 분실");
        mvc.perform(patch("/api/v1/projects/{id}/wa/cards/{c}", p.getProjectId(), id).with(user(pm.getUsername())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":true}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));
    }

    @Test
    @DisplayName("지금 가져오기: 소지자 거래만 저장하고(뒤 4자리 같은 다른 사람 거래는 버림), 모르는 상태 코드는 건너뛴다. 다시 받으면 바뀐 것만 갱신")
    void syncFiltersHolder() throws Exception {
        registerHolderCard();
        fake.add(txn("VW-1-" + card, "1111-2222-3333-" + card, holder, "가상 부품상", 120_000, "결재완료"));
        fake.add(txn("VW-2-" + card, card, holder, "가상 문구점", 8_000, "진행중"));
        fake.add(txn("VW-3-" + card, card, member, "가상 서점", 30_000, "결재완료")); // 다른 소지자
        fake.add(txn("VW-4-" + card, card, holder, "가상 식당", 40_000, "보류"));     // 매핑 없음

        sync(pm).andExpect(status().isOk())
            .andExpect(jsonPath("$.cards").value(1)).andExpect(jsonPath("$.fetched").value(4))
            .andExpect(jsonPath("$.created").value(2)).andExpect(jsonPath("$.skippedHolder").value(1))
            .andExpect(jsonPath("$.unknownStatus").value(1));
        assertThat(jdbc.queryForList("SELECT last4 FROM wa_transaction WHERE wa_key LIKE ?", String.class, "VW-%-" + card))
            .containsOnly(card);

        sync(pm).andExpect(jsonPath("$.created").value(0)).andExpect(jsonPath("$.updated").value(0)); // 그대로면 갱신 없음
        fake.setStatus("VW-2-" + card, "결재완료");
        sync(pm).andExpect(jsonPath("$.created").value(0)).andExpect(jsonPath("$.updated").value(1));
        txns(pm).andExpect(jsonPath("$.items[*].waStatus", everyItem(is("APPROVED"))));
    }

    @Test
    @DisplayName("거래 보기: PM은 금액까지, 소지자는 자기 카드 금액(금액 권한 없어도, C-13), 다른 참여자는 미매칭 거래를 보지 못한다")
    void listVisibility() throws Exception {
        registerHolderCard();
        fake.add(txn("VW-5-" + card, card, holder, "가상 부품상", 120_000, "결재완료"));
        sync(pm).andExpect(status().isOk());

        txns(pm).andExpect(status().isOk()).andExpect(jsonPath("$.limitedView").value(false))
            .andExpect(jsonPath("$.items[0].amount").value(120000)).andExpect(jsonPath("$.items[0].merchant").value("가상 부품상"));
        txns(holder).andExpect(jsonPath("$.limitedView").value(true))
            .andExpect(jsonPath("$.items", hasSize(1))).andExpect(jsonPath("$.items[0].amount").value(120000))
            .andExpect(jsonPath("$.items[0].amountMasked").value(false));
        txns(member).andExpect(jsonPath("$.limitedView").value(true)).andExpect(jsonPath("$.items", hasSize(0)));
        txns(outsider).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/projects/{id}/wa/transactions?status=WRONG", p.getProjectId()).with(user(pm.getUsername())))
            .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("지금 가져오기: 카드가 없는 참여자는 403, WA 실패는 502 WA_ERROR. 현황은 버튼 권한을 알려 준다")
    void syncPermissionAndFailure() throws Exception {
        registerHolderCard();
        sync(member).andExpect(status().isForbidden());
        sync(holder).andExpect(status().isOk());
        fake.failNext();
        sync(pm).andExpect(status().isBadGateway()).andExpect(jsonPath("$.reason").value("WA_ERROR"));

        mvc.perform(get("/api/v1/projects/{id}/wa/status", p.getProjectId()).with(user(holder.getUsername())))
            .andExpect(jsonPath("$.enabled").value(true)).andExpect(jsonPath("$.canManageCards").value(false))
            .andExpect(jsonPath("$.canSync").value(true)).andExpect(jsonPath("$.activeCards").value(1));
        mvc.perform(get("/api/v1/projects/{id}/wa/status", p.getProjectId()).with(user(member.getUsername())))
            .andExpect(jsonPath("$.canSync").value(false));
    }

    @Test
    @DisplayName("기밀 사업은 참여자 PM도 403 SECRET, 보관 사업은 등록·가져오기 403")
    void secretAndArchived() throws Exception {
        Project secret = project(em, "가상 기밀 카드 사업", "GOV", "SECRET", "D881");
        member(em, secret, pm, "PM");
        register(pm, secret, "{\"last4\":\"1111\",\"holderName\":\"가상 공용\"}")
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("SECRET"));
        mvc.perform(get("/api/v1/projects/{id}/wa/status", secret.getProjectId()).with(user(pm.getUsername())))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("SECRET"));

        registerHolderCard();
        p.setArchivedAt(OffsetDateTime.now());
        em.flush();
        sync(pm).andExpect(status().isForbidden());
        register(pm, p, "{\"last4\":\"1111\",\"holderName\":\"가상 공용\"}").andExpect(status().isForbidden());
    }
}
