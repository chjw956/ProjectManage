package com.example.projtrack.docqa.web;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.budget.BudgetService;
import com.example.projtrack.budget.dto.BudgetDtos;
import com.example.projtrack.collab.AttachmentService;
import com.example.projtrack.evidence.EvidenceService;
import com.example.projtrack.evidence.dto.EvidenceDtos;
import com.example.projtrack.gov.GovGrantService;
import com.example.projtrack.gov.ObligationService;
import com.example.projtrack.gov.dto.GovDtos;
import com.example.projtrack.gov.dto.ObligationDtos;
import com.example.projtrack.project.domain.Project;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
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
import java.time.Clock;
import java.time.LocalDate;

import static com.example.projtrack.support.AuthFixture.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 증적 챗봇 규칙 응답 (slice-evidence-qa.md §C, 결정 U-1~U-6). 값은 기존 서비스에서 꺼내므로
 * 금액 가림·증빙 누락 계산이 화면과 같아야 한다. 모든 사업·금액은 가상이다.
 */
@SpringBootTest(properties = {
    "docqa.enabled=true",
    "docqa.async=false",
    "docqa.index.cron=-",
    "docqa.index.poll-delay=1h",
    "docqa.rate-limit=1000",
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class DocQaRulesApiTest {

    @Autowired MockMvc mvc;
    @Autowired BudgetService budget;
    @Autowired GovGrantService grants;
    @Autowired ObligationService obligations;
    @Autowired EvidenceService evidence;
    @Autowired AttachmentService attachments;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;
    @PersistenceContext EntityManager em;

    Project p, internal;
    AppUser pm, member, pmo, admin;
    Long paidId, delayedId, lineId;
    LocalDate today;

    @BeforeEach
    void setUp() {
        today = LocalDate.now(clock);
        p = project(em, "가상 규칙 과제", "GOV", "NORMAL", "D772");
        internal = project(em, "가상 사내 규칙 사업", "INTERNAL", "NORMAL", "D772");
        pm = activeUser(em, "rpm", "D772");
        member = activeUser(em, "rmem", "D772");
        pmo = com.example.projtrack.support.AuthFixture.user(em, "rpmo", "D998", false, "ACTIVE", "PMO");
        admin = com.example.projtrack.support.AuthFixture.user(em, "radm", "D996", false, "ACTIVE", "SYS_ADMIN");
        member(em, p, pm, "PM");
        member(em, p, member, "MEMBER");
        member(em, internal, pm, "PM");
        member(em, internal, member, "MEMBER");

        loginAs(pm);
        grants.saveGrant(p.getProjectId(), new GovDtos.GrantRequest("FAKE-QB", "가상기관", today.minusMonths(6),
            today.plusMonths(6), new BigDecimal("50000000"), new BigDecimal("10000000"), null));
        lineId = grants.createLine(p.getProjectId(), new GovDtos.LineRequest("가상 연구장비비", new BigDecimal("50000000"), null)).lineId();
        grants.createLine(p.getProjectId(), new GovDtos.LineRequest("가상 인건비", new BigDecimal("10000000"), null));
        paidId = payment("가상 서버 도입", "ADVANCE", today.minusDays(30), today.minusDays(20));
        delayedId = payment("가상 클라우드 구축", "ADVANCE", today.minusDays(5), null);
        payment("가상 라벨링 용역", "FINAL", today.plusDays(40), null);
        obligations.create(p.getProjectId(), new ObligationDtos.Request("REPORT", "가상 1차 중간보고", today.plusDays(7), null, null));
        obligations.create(p.getProjectId(), new ObligationDtos.Request("SETTLEMENT", "가상 사업비 정산", today.minusDays(3), null, null));
        // 서버 도입 선금의 세금계산서는 제출 (파일 링크)
        EvidenceDtos.Item tax = evidence.overview(p.getProjectId(), "PAYMENT", paidId).items().stream()
            .filter(i -> i.typeName().equals("세금계산서")).findFirst().orElseThrow();
        attachments.add(p.getProjectId(), "EVIDENCE", tax.evidenceItemId(), "가상 세금계산서", "URL",
            "https://gw.example.internal/fake/tax");
        em.flush();
        logout();
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private Long payment(String name, String type, LocalDate planned, LocalDate actual) {
        return budget.create(p.getProjectId(), new BudgetDtos.PaymentRequest(name, type, "OWN", planned,
            new BigDecimal("60000000"), actual, actual == null ? null : new BigDecimal("60000000"), false, null, null, null,
            null, lineId)).paymentId();
    }

    private ResultActions ask(AppUser u, Project project, String body) throws Exception {
        return mvc.perform(post("/api/v1/projects/{id}/docqa/ask", project.getProjectId())
            .with(user(u.getUsername())).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions ask(AppUser u, String question) throws Exception {
        return ask(u, p, "{\"question\": \"" + question + "\"}");
    }

    @Test
    @DisplayName("증빙 누락: 실집행 있는 집행 항목의 미제출 + 기한 지난 의무 일정, 비목별 건수, 이어 묻기 버튼")
    void evidenceMissing() throws Exception {
        ask(member, "증빙 누락 보여줘")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.intent").value("EVIDENCE_MISSING"))
            .andExpect(jsonPath("$.message", startsWith("증빙 누락 4건입니다. 비목별: 가상 연구장비비 2건")))
            .andExpect(jsonPath("$.items", hasSize(4)))
            .andExpect(jsonPath("$.items[*].kind", everyItem(is("EVIDENCE"))))
            .andExpect(jsonPath("$.passages", hasSize(0)))
            .andExpect(jsonPath("$.followUps[*].label", contains("확인 대기 증빙 보기", "본문에서도 찾기")))
            .andExpect(jsonPath("$.followUps[1].action.intent").value("FILE_SEARCH"))
            .andExpect(jsonPath("$.followUps[1].action.q").value("증빙 누락 보여줘"));
        ask(member, "확인 대기 증빙 있어?")
            .andExpect(jsonPath("$.intent").value("EVIDENCE_UNCONFIRMED"))
            .andExpect(jsonPath("$.message").value("제출됐지만 확인완료가 아닌 증빙 1건입니다."));
    }

    @Test
    @DisplayName("증빙 파일 위치: 상태 문장과 연결 파일 링크 (금액 권한과 무관, U-2)")
    void evidenceFind() throws Exception {
        ask(member, "가상 서버 도입 세금계산서 어디 있어?")
            .andExpect(jsonPath("$.intent").value("EVIDENCE_FIND"))
            .andExpect(jsonPath("$.message").value(
                "가상 서버 도입 선금의 세금계산서는 제출되어 확인을 기다리고 있습니다. 연결된 파일 1개를 아래에 붙였습니다."))
            .andExpect(jsonPath("$.items[0].kind").value("EVIDENCE"))
            .andExpect(jsonPath("$.items[0].status").value("SUBMITTED"))
            .andExpect(jsonPath("$.items[1].kind").value("FILE"))
            .andExpect(jsonPath("$.items[1].url").value("https://gw.example.internal/fake/tax"));
        ask(member, "가상 서버 도입 검수조서")
            .andExpect(jsonPath("$.message", startsWith("가상 서버 도입 선금의 검수조서는 미제출입니다. 실집행일은 ")));
    }

    @Test
    @DisplayName("되묻기: 선금이 둘이면 후보 버튼, 버튼 행동을 보내면 그 항목만")
    void whichOne() throws Exception {
        ask(member, "선금 증빙 어디 있어?")
            .andExpect(jsonPath("$.intent").value("EVIDENCE_FIND"))
            .andExpect(jsonPath("$.message").value("어느 항목인가요?"))
            .andExpect(jsonPath("$.choices[*].label", containsInAnyOrder("가상 서버 도입 선금", "가상 클라우드 구축 선금")))
            .andExpect(jsonPath("$.choices[0].action.targetType").value("PAYMENT"))
            .andExpect(jsonPath("$.followUps", hasSize(0)));
        ask(member, p, "{\"question\": \"가상 클라우드 구축\", \"action\": {\"intent\": \"EVIDENCE_FIND\", \"q\": \"선금 증빙 어디 있어?\","
            + " \"targetType\": \"PAYMENT\", \"targetId\": " + delayedId + "}}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.message").value("증빙 3건을 찾았습니다."))
            .andExpect(jsonPath("$.items[*].label", everyItem(startsWith("가상 클라우드 구축 선금 · "))))
            .andExpect(jsonPath("$.followUps[0].action.q").value("선금 증빙 어디 있어?"));
    }

    @Test
    @DisplayName("다음 기한: 기한 넘긴 일정 먼저, D-day·남은 증빙")
    void obligationNext() throws Exception {
        ask(member, "다음 보고 기한 언제야?")
            .andExpect(jsonPath("$.intent").value("OBLIGATION_NEXT"))
            .andExpect(jsonPath("$.message", startsWith("기한을 넘긴 일정이 1건 있습니다. 가장 오래된 것은 가상 사업비 정산, ")))
            .andExpect(jsonPath("$.items", hasSize(2)))
            .andExpect(jsonPath("$.items[0].status").value("OVERDUE"))
            .andExpect(jsonPath("$.items[1].sub", containsString("D-7 · 대기 · 남은 증빙 2건")))
            .andExpect(jsonPath("$.followUps[*].label", contains("증빙 누락 보기", "본문에서도 찾기")));
    }

    @Test
    @DisplayName("비목·집행 항목: 금액은 예산 금액 권한자(PM)에게만, 참여자는 집행률·상태만")
    void amountMasking() throws Exception {
        ask(member, "가상 연구장비비 얼마나 썼어?")
            .andExpect(jsonPath("$.intent").value("BUDGET_LINE_STATUS"))
            .andExpect(jsonPath("$.message").value("가상 연구장비비 집행률은 120%입니다(집행 1건)."))
            .andExpect(jsonPath("$.items[0].sub", not(containsString("백만원"))));
        ask(pm, "가상 연구장비비 얼마나 썼어?")
            .andExpect(jsonPath("$.message").value(
                "가상 연구장비비 집행률은 120%입니다(집행 1건). 예산 50백만원 중 60백만원 집행, 잔액 -10백만원."));
        ask(member, "가상 서버 도입 집행됐어?")
            .andExpect(jsonPath("$.intent").value("PAYMENT_STATUS"))
            .andExpect(jsonPath("$.message", allOf(startsWith("가상 서버 도입은 집행입니다."),
                not(containsString("백만원")), endsWith("증빙 누락 2건."))));
        ask(pm, "가상 서버 도입 집행됐어?")
            .andExpect(jsonPath("$.message", containsString("계획금액 60백만원")));
        ask(member, "비목별 집행률 알려줘")
            .andExpect(jsonPath("$.message").value("비목 2개, 전체 집행률은 100%입니다."))
            .andExpect(jsonPath("$.items", hasSize(2)));
    }

    @Test
    @DisplayName("집행 목록: 지연만, 선금만")
    void paymentList() throws Exception {
        ask(member, "지연된 집행 있어?")
            .andExpect(jsonPath("$.intent").value("PAYMENT_STATUS"))
            .andExpect(jsonPath("$.message").value("지연된 집행 항목 1건입니다(지연 1건)."))
            .andExpect(jsonPath("$.items[0].label").value("가상 클라우드 구축"));
        ask(member, "선금 언제 집행돼?")
            .andExpect(jsonPath("$.message").value("선금 집행 항목 2건입니다(지연 1건)."));
    }

    @Test
    @DisplayName("도움말·추천 질문 버튼(intent 없음 = 새 질문), 현황의 추천 질문")
    void helpAndSuggestions() throws Exception {
        ask(member, "도움말")
            .andExpect(jsonPath("$.intent").value("HELP"))
            .andExpect(jsonPath("$.choices", hasSize(5)))
            .andExpect(jsonPath("$.choices[0].action.q").value("증빙 누락 보여줘"));
        ask(member, p, "{\"question\": \"증빙 누락 보여줘\", \"action\": {\"q\": \"증빙 누락 보여줘\"}}")
            .andExpect(jsonPath("$.intent").value("EVIDENCE_MISSING"));
        mvc.perform(get("/api/v1/projects/{id}/docqa/status", p.getProjectId()).with(user(member.getUsername())))
            .andExpect(jsonPath("$.suggestions", hasItem("다음 보고 기한 언제야?")));
        mvc.perform(get("/api/v1/projects/{id}/docqa/status", internal.getProjectId()).with(user(member.getUsername())))
            .andExpect(jsonPath("$.suggestions", not(hasItem("증빙 누락 보여줘"))));
    }

    @Test
    @DisplayName("사내 사업에서 정부사업 전용 질문: 안내 + 본문 검색. 집행 질문은 사내도 답한다")
    void internalProject() throws Exception {
        ask(member, internal, "{\"question\": \"증빙 누락 보여줘\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.intent").value("FILE_SEARCH"))
            .andExpect(jsonPath("$.message", startsWith("증빙·의무 일정·비목은 정부사업에서만 물어볼 수 있습니다.")));
        ask(member, internal, "{\"question\": \"지연된 집행 있어?\"}")
            .andExpect(jsonPath("$.intent").value("PAYMENT_STATUS"))
            .andExpect(jsonPath("$.message").value("지연된 집행 항목이 없습니다."));
    }

    @Test
    @DisplayName("버튼 행동 검증: 모르는 의도 400, 다른 사업의 대상 404, 본문 검색 행동")
    void actionValidation() throws Exception {
        ask(member, p, "{\"question\": \"x\", \"action\": {\"intent\": \"BOGUS\"}}").andExpect(status().isBadRequest());
        ask(member, internal, "{\"question\": \"x\", \"action\": {\"intent\": \"PAYMENT_STATUS\", \"targetType\": \"PAYMENT\","
            + " \"targetId\": " + paidId + "}}").andExpect(status().isNotFound());
        ask(member, p, "{\"question\": \"x\", \"action\": {\"intent\": \"FILE_SEARCH\", \"q\": \"가상 납품일\"}}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.intent").value("FILE_SEARCH"));
    }

    @Test
    @DisplayName("증빙 유형 별칭: PMO가 저장하면 챗봇 사전에 바로 들어간다, 감사 로그에 남는다")
    void aliases() throws Exception {
        Long typeId = jdbc.queryForObject("SELECT evidence_type_id FROM evidence_type WHERE code = 'INSPECTION'", Long.class);
        mvc.perform(put("/api/v1/evidence-types/{id}", typeId).with(user(pmo.getUsername())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\": \"INSPECTION\", \"name\": \"검수조서\", \"defaultTarget\": \"PAYMENT\", \"aliases\": \" 가상납품확인, 가상납품확인 ,검수확인서\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.aliases", contains("가상납품확인", "검수확인서")));
        em.flush(); // MockMvc가 테스트 트랜잭션을 함께 쓰므로 JDBC 사전이 보게 내보낸다
        mvc.perform(put("/api/v1/evidence-types/{id}", typeId).with(user(member.getUsername())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\": \"INSPECTION\", \"name\": \"검수조서\", \"aliases\": \"x\"}"))
            .andExpect(status().isForbidden());
        ask(member, "가상 서버 도입 가상납품확인 어디 있어?")
            .andExpect(jsonPath("$.intent").value("EVIDENCE_FIND"))
            .andExpect(jsonPath("$.message", startsWith("가상 서버 도입 선금의 검수조서는")));
    }

    @Test
    @DisplayName("관리자 현황: 의도별 질문 수 (질문 본문 없음)")
    void adminStats() throws Exception {
        ask(member, "증빙 누락 보여줘");
        ask(member, "가상 아무 말 문장");
        mvc.perform(get("/api/v1/admin/docqa").with(user(admin.getUsername())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.questions.total", greaterThanOrEqualTo(2)))
            .andExpect(jsonPath("$.questions.unrecognized", greaterThanOrEqualTo(1)))
            .andExpect(jsonPath("$.questions.byIntent.EVIDENCE_MISSING", greaterThanOrEqualTo(1)));
    }
}
