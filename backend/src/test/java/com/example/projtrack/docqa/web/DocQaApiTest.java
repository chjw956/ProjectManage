package com.example.projtrack.docqa.web;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.docqa.index.DocIndexService;
import com.example.projtrack.nas.domain.ProjectFolder;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 증적 챗봇 API (slice-evidence-qa.md §B·§D·§F, 결정 T-1~T-4). 권한 필수 케이스: 비참여자, 기밀, 예산 금액.
 * 모든 사업·파일·금액은 가상이다.
 */
@SpringBootTest(properties = {
    "docqa.enabled=true",
    "docqa.async=false",
    "docqa.index.cron=-",
    "docqa.index.poll-delay=1h",
    "docqa.rate-limit=5",
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class DocQaApiTest {

    static Path nasRoot;

    @DynamicPropertySource
    static void nas(DynamicPropertyRegistry r) throws IOException {
        nasRoot = Files.createTempDirectory("nas-docqa-api");
        r.add("nas.allowed-roots[0]", () -> nasRoot.toString());
    }

    @Autowired MockMvc mvc;
    @Autowired DocIndexService indexService;
    @Autowired DocQaRateLimiter rateLimiter;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    Project p;
    Path dir;
    ProjectFolder folder;
    AppUser pm, member, head, pmo, outsider, retired, admin;

    @BeforeEach
    void setUp() throws IOException {
        rateLimiter.reset();
        jdbc.update("INSERT INTO dept (dept_code, dept_name, created_by, updated_by) VALUES ('D771', '가상 챗봇팀', 't', 't') ON CONFLICT DO NOTHING");
        p = project(em, "가상 챗봇 사업", "GOV", "NORMAL", "D771");
        pm = activeUser(em, "qpm", "D771");
        member = activeUser(em, "qmem", "D999");
        head = com.example.projtrack.support.AuthFixture.user(em, "qhead", "D771", true, "ACTIVE");
        pmo = com.example.projtrack.support.AuthFixture.user(em, "qpmo", "D998", false, "ACTIVE", "PMO");
        outsider = activeUser(em, "qout", "D997");
        retired = com.example.projtrack.support.AuthFixture.user(em, "qret", "D771", false, "RETIRED");
        admin = com.example.projtrack.support.AuthFixture.user(em, "qadm", "D996", false, "ACTIVE", "SYS_ADMIN");
        member(em, p, pm, "PM");
        member(em, p, member, "MEMBER");
        member(em, p, retired, "MEMBER");
        dir = Files.createDirectories(nasRoot.resolve("p-" + UUID.randomUUID()));
        folder = folder(p, dir);
    }

    private ProjectFolder folder(Project project, Path path) {
        ProjectFolder f = new ProjectFolder();
        f.setProject(project);
        f.setLabel("증적자료");
        f.setNasPath(path.toString());
        em.persist(f);
        em.flush();
        return f;
    }

    private void write(Path base, String rel, String text) throws IOException {
        Path f = base.resolve(rel);
        Files.createDirectories(f.getParent());
        Files.writeString(f, text, StandardCharsets.UTF_8);
    }

    private void index(Project project) {
        indexService.scanProject(project.getProjectId());
        indexService.processQueue();
    }

    private ResultActions ask(AppUser u, Project project, String question) throws Exception {
        return mvc.perform(post("/api/v1/projects/{id}/docqa/ask", project.getProjectId())
            .with(user(u.getUsername())).with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"question\": \"" + question + "\"}"));
    }

    private void seed() throws IOException {
        write(dir, "가상 검수조서.txt", "가상 장비 검수조서. 납품일은 2026-05-10이며 검수 결과 합격.");
        write(dir, "정산/가상 세금계산서 선금.txt", "선금 세금계산서 공급가액 30,000,000원");
        write(dir, "가상 회의록.txt", "1차 회의: 납품 일정 협의\n\n선금 지급 금액 10,000,000원 확인");
        index(p);
    }

    @Test
    @DisplayName("참여자: 본문 문단·원본 키·위치·일치 위치를 받는다. 금액 민감 문단은 빼고 뺀 수만 알린다")
    void memberSearch() throws Exception {
        seed();
        ask(member, p, "검수조서 납품일 어디 있어?")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.intent").value("FILE_SEARCH"))
            .andExpect(jsonPath("$.passages[0].fileName").value("가상 검수조서.txt"))
            .andExpect(jsonPath("$.passages[0].fileKey").isNotEmpty())
            .andExpect(jsonPath("$.passages[0].text", containsString("납품일은 2026-05-10")))
            .andExpect(jsonPath("$.passages[0].matches[0].start").value(6))
            .andExpect(jsonPath("$.items", hasSize(0)))
            .andExpect(jsonPath("$.choices", hasSize(0)));

        // 파일명(세금계산서)·문단 금액 형식(…원) → 금액 권한 없는 참여자는 못 본다
        ask(member, p, "선금 내용")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.passages", hasSize(0)))
            .andExpect(jsonPath("$.excludedSensitive").value(2))
            .andExpect(jsonPath("$.message", containsString("금액 권한이 필요한 자료 2건")));
    }

    @Test
    @DisplayName("PM(예산 금액 권한)은 금액 민감 문단도 받는다")
    void pmSeesSensitive() throws Exception {
        seed();
        ask(pm, p, "선금 내용")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.passages", hasSize(2)))
            .andExpect(jsonPath("$.excludedSensitive").value(0));
    }

    @Test
    @DisplayName("조회 권한: 소관 팀장 허용, 비참여자·퇴사자 403")
    void readScope() throws Exception {
        seed();
        ask(head, p, "검수").andExpect(status().isOk());
        ask(outsider, p, "검수").andExpect(status().isForbidden());
        ask(retired, p, "검수").andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("PMO 비참여 조회: 허용되고 감사 로그 READ에 via=DOCQA. 질문 본문은 어디에도 남지 않는다")
    void pmoAudited() throws Exception {
        seed();
        ask(pmo, p, "가상비밀단어 검수").andExpect(status().isOk());
        String detail = jdbc.queryForObject("SELECT detail FROM audit_log WHERE project_id = ? AND action = 'READ' AND actor_user_id = ?",
            String.class, p.getProjectId(), pmo.getUserId());
        assertThat(detail).contains("\"via\"").contains("DOCQA");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE detail::text LIKE '%가상비밀단어%'", Long.class)).isZero();
    }

    @Test
    @DisplayName("기밀 사업: 참여자도 403(reason SECRET), PMO는 조회 권한부터 403")
    void secret() throws Exception {
        Project s = project(em, "가상 기밀 사업", "GOV", "SECRET", "D771");
        member(em, s, pm, "PM");
        ask(pm, s, "검수").andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("SECRET"));
        mvc.perform(get("/api/v1/projects/{id}/docqa/status", s.getProjectId()).with(user(pm.getUsername())))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.reason").value("SECRET"));
        ask(pmo, s, "검수").andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("다른 사업의 문단은 나오지 않는다. 한 파일에서 최대 2개, 전체 5개")
    void scopeAndLimits() throws Exception {
        Project other = project(em, "가상 다른 사업", "INTERNAL", "NORMAL", "D771");
        member(em, other, pm, "PM");
        Path otherDir = Files.createDirectories(nasRoot.resolve("o-" + UUID.randomUUID()));
        folder(other, otherDir);
        write(otherDir, "다른 사업 메모.txt", "다른 사업 검수 메모");
        index(other);

        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 4; i++) many.append("가상 검수 항목 ").append(i).append(". ").append("가".repeat(400)).append("\n\n");
        write(dir, "긴 검수 문서.txt", many.toString());
        for (int i = 0; i < 5; i++) write(dir, "가상 검수 " + i + ".txt", "검수 메모 " + i);
        index(p);

        ask(pm, p, "검수")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.passages", hasSize(5)))
            .andExpect(jsonPath("$.passages[*].fileName", not(hasItem("다른 사업 메모.txt"))))
            .andExpect(result -> {
                String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
                assertThat(body.split("긴 검수 문서.txt", -1).length - 1).isLessThanOrEqualTo(2);
            });
    }

    @Test
    @DisplayName("검색어가 없는 질문(꼬리말·1글자뿐)은 안내만. 길이 초과·빈 질문은 400")
    void questionValidation() throws Exception {
        seed();
        ask(member, p, "어디 있어?").andExpect(status().isOk())
            .andExpect(jsonPath("$.passages", hasSize(0)))
            .andExpect(jsonPath("$.message", containsString("두 글자 이상")));
        ask(member, p, " ").andExpect(status().isBadRequest());
        ask(member, p, "가".repeat(301)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("사용자당 분당 질문 수를 넘으면 429 (reason RATE_LIMIT)")
    void rateLimit() throws Exception {
        for (int i = 0; i < 5; i++) ask(member, p, "검수").andExpect(status().isOk());
        ask(member, p, "검수").andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.reason").value("RATE_LIMIT"));
        ask(pm, p, "검수").andExpect(status().isOk());   // 다른 사용자는 따로 센다
    }

    @Test
    @DisplayName("현황: 건수와 다시 색인 버튼(PM만). 폴더가 없으면 NO_FOLDER, 빈 색인에 물으면 안내")
    void indexStatus() throws Exception {
        seed();
        write(dir, "사진.jpg", "x");
        index(p);
        mvc.perform(get("/api/v1/projects/{id}/docqa/status", p.getProjectId()).with(user(pm.getUsername())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.enabled").value(true))
            .andExpect(jsonPath("$.indexed").value(3))
            .andExpect(jsonPath("$.skipped").value(1))
            .andExpect(jsonPath("$.reasonDisabled").doesNotExist())
            .andExpect(jsonPath("$.canReindex").value(true));
        mvc.perform(get("/api/v1/projects/{id}/docqa/status", p.getProjectId()).with(user(member.getUsername())))
            .andExpect(jsonPath("$.canReindex").value(false));

        Project empty = project(em, "가상 폴더 없는 사업", "INTERNAL", "NORMAL", "D771");
        member(em, empty, pm, "PM");
        mvc.perform(get("/api/v1/projects/{id}/docqa/status", empty.getProjectId()).with(user(pm.getUsername())))
            .andExpect(jsonPath("$.reasonDisabled").value("NO_FOLDER"));
        ask(pm, empty, "검수").andExpect(status().isOk())
            .andExpect(jsonPath("$.message", containsString("등록된 폴더가 없어")));
    }

    @Test
    @DisplayName("실패·건너뜀 목록은 활성 PM만. 상태 값이 틀리면 400")
    void problemFiles() throws Exception {
        write(dir, "사진.jpg", "x");
        index(p);
        mvc.perform(get("/api/v1/projects/{id}/docqa/files?status=SKIPPED", p.getProjectId()).with(user(pm.getUsername())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].fileName").value("사진.jpg"))
            .andExpect(jsonPath("$[0].skipReason").value("UNSUPPORTED"));
        mvc.perform(get("/api/v1/projects/{id}/docqa/files", p.getProjectId()).with(user(member.getUsername())))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/projects/{id}/docqa/files?status=INDEXED", p.getProjectId()).with(user(pm.getUsername())))
            .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("다시 색인: PM은 202이고 색인기 버전을 낮춘다. 참여자 403, 보관 사업 403")
    void reindex() throws Exception {
        seed();
        mvc.perform(post("/api/v1/projects/{id}/docqa/reindex", p.getProjectId()).with(user(member.getUsername())).with(csrf()))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/projects/{id}/docqa/reindex", p.getProjectId()).with(user(pm.getUsername())).with(csrf()))
            .andExpect(status().isAccepted());
        assertThat(jdbc.queryForObject("SELECT max(indexer_version) FROM doc_index_file WHERE project_id = ?", Integer.class,
            p.getProjectId())).isZero();
        // 커밋 뒤 훑기가 하는 일: 다시 대기 → 색인
        index(p);
        assertThat(jdbc.queryForObject("SELECT min(indexer_version) FROM doc_index_file WHERE project_id = ?", Integer.class,
            p.getProjectId())).isEqualTo(DocIndexService.INDEXER_VERSION);

        jdbc.update("UPDATE project SET archived_at = now() WHERE project_id = ?", p.getProjectId());
        em.refresh(p);
        mvc.perform(post("/api/v1/projects/{id}/docqa/reindex", p.getProjectId()).with(user(pm.getUsername())).with(csrf()))
            .andExpect(status().isForbidden());
        ask(member, p, "검수").andExpect(status().isOk());   // 보관 사업도 묻기는 된다
    }

    @Test
    @DisplayName("예산 자료 폴더 표시: 활성 PM만, 타임라인 FOLDER_CHANGED, 폴더 목록에 보인다. 표시하면 그 아래 문단은 금액 권한자만")
    void amountSensitiveFolder() throws Exception {
        write(dir, "가상 검수 메모.txt", "검수 일정 메모");
        index(p);
        String path = "/api/v1/projects/{id}/folders/{fid}/amount-sensitive";
        mvc.perform(patch(path, p.getProjectId(), folder.getFolderId()).with(user(member.getUsername())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"amountSensitive\": true}"))
            .andExpect(status().isForbidden());
        mvc.perform(patch(path, p.getProjectId(), folder.getFolderId()).with(user(pm.getUsername())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"amountSensitive\": true, \"reason\": \"가상 예산 폴더\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.amountSensitive").value(true));
        mvc.perform(get("/api/v1/projects/{id}/folders", p.getProjectId()).with(user(member.getUsername())))
            .andExpect(jsonPath("$[0].amountSensitive").value(true));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM timeline_event WHERE project_id = ? AND type = 'FOLDER_CHANGED' AND summary LIKE '%예산 자료 표시 켬%'",
            Long.class, p.getProjectId())).isEqualTo(1);

        index(p);   // 커밋 뒤 계기가 하는 일
        ask(member, p, "검수").andExpect(jsonPath("$.passages", hasSize(0))).andExpect(jsonPath("$.excludedSensitive").value(1));
        ask(pm, p, "검수").andExpect(jsonPath("$.passages", hasSize(1)));
    }

    @Test
    @DisplayName("관리자 현황·미리보기: SYS_ADMIN만, 사업 ID와 건수만 (파일명 없음)")
    void admin() throws Exception {
        seed();
        mvc.perform(get("/api/v1/admin/docqa").with(user(pm.getUsername()))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/docqa").with(user(admin.getUsername())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.projects[?(@.projectId == " + p.getProjectId() + ")].indexed").value(hasItem(3)))
            .andExpect(result -> assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain("검수조서"));
        mvc.perform(post("/api/v1/admin/docqa/estimate").with(user(admin.getUsername())).with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.projects[?(@.projectId == " + p.getProjectId() + ")].files").value(hasItem(3)))
            .andExpect(jsonPath("$.byExtension.txt", greaterThanOrEqualTo(3)))
            .andExpect(result -> assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain("검수조서"));
        mvc.perform(post("/api/v1/admin/docqa/estimate").with(user(pm.getUsername())).with(csrf()))
            .andExpect(status().isForbidden());
    }
}
