package com.example.projtrack.auth;

import com.example.projtrack.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * local 프로필: X-Dev-User로 사용자 전환 + 시드(R__seed_local.sql)의 권한 시점 확인.
 * 시드 적용 여부가 개인 application-local.yml에 좌우되지 않도록 flyway 경로를 직접 지정한다.
 *
 * <p>시드 사업: 1=ERP(사내, D100), 2=AI(정부, D200), 3=가상 기밀 사업(SECRET, D100)</p>
 */
@SpringBootTest(properties = {
    "spring.flyway.locations=classpath:db/migration,classpath:db/seed",
    "local.dev-user=kminj",
    "ehr.sync.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("local")
@Import(TestcontainersConfiguration.class)
class LocalProfileSeedAccessTest {

    @Autowired MockMvc mockMvc;

    @Test
    @DisplayName("헤더 없음 → 기본 사용자(kminj)")
    void defaultUser() throws Exception {
        mockMvc.perform(get("/api/v1/me"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.username").value("kminj"));
    }

    @Test
    @DisplayName("X-Dev-User → 해당 사용자로 전환")
    void switchUser() throws Exception {
        mockMvc.perform(get("/api/v1/me").header("X-Dev-User", "choisj"))
            .andExpect(jsonPath("$.username").value("choisj"))
            .andExpect(jsonPath("$.deptHead").value(true));
    }

    @Test
    @DisplayName("PM(kminj): ERP·AI·기밀 사업 모두 전체 정보")
    void pmView() throws Exception {
        mockMvc.perform(get("/api/v1/projects").header("X-Dev-User", "kminj"))
            .andExpect(jsonPath("$", hasSize(3)))
            .andExpect(jsonPath("$[?(@.masked == true)]", hasSize(0)));
    }

    @Test
    @DisplayName("참여자(parkth): ERP만")
    void memberView() throws Exception {
        mockMvc.perform(get("/api/v1/projects").header("X-Dev-User", "parkth"))
            .andExpect(jsonPath("$[*].projectId", containsInAnyOrder(1)));
    }

    @Test
    @DisplayName("팀장(choisj): ERP 전체 + 기밀 사업 이름·상태만, AI(타 부서)는 없음. 기밀 사업 홈은 403")
    void deptHeadView() throws Exception {
        mockMvc.perform(get("/api/v1/projects").header("X-Dev-User", "choisj"))
            .andExpect(jsonPath("$[*].projectId", containsInAnyOrder(1, 3)))
            .andExpect(jsonPath("$[?(@.projectId == 1)].masked").value(false))
            .andExpect(jsonPath("$[?(@.projectId == 3)].masked").value(true))
            .andExpect(jsonPath("$[?(@.projectId == 3)].name").value("가상 소재 공정 고도화 과제"))
            .andExpect(jsonPath("$[?(@.projectId == 3)].progress").value(org.hamcrest.Matchers.contains((Object) null)));

        mockMvc.perform(get("/api/v1/projects/1").header("X-Dev-User", "choisj")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/projects/3").header("X-Dev-User", "choisj")).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("비참여자(jungha): 목록 비어 있음, 사업 홈 403")
    void outsiderView() throws Exception {
        mockMvc.perform(get("/api/v1/projects").header("X-Dev-User", "jungha"))
            .andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(get("/api/v1/projects/1").header("X-Dev-User", "jungha"))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("퇴사자(hanyr): 목록 비어 있음, 과거 참여 사업도 403")
    void retiredView() throws Exception {
        mockMvc.perform(get("/api/v1/projects").header("X-Dev-User", "hanyr"))
            .andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(get("/api/v1/projects/1").header("X-Dev-User", "hanyr"))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("AI 사업 PM(lseoy): ERP(참여)·AI(PM), 기밀 사업 없음 (GOV_MANAGER 해제)")
    void govManagerView() throws Exception {
        mockMvc.perform(get("/api/v1/projects").header("X-Dev-User", "lseoy"))
            .andExpect(jsonPath("$[*].projectId", containsInAnyOrder(1, 2)));
    }

    @Test
    @DisplayName("잘못된 형식의 헤더 값 → 무시하고 기본 사용자")
    void invalidHeaderIgnored() throws Exception {
        mockMvc.perform(get("/api/v1/me").header("X-Dev-User", "a b;drop"))
            .andExpect(jsonPath("$.username").value("kminj"));
    }

    @Test
    @DisplayName("PMO(yoonsj): 일반 사업 전체 조회 + 기밀 사업은 이름·상태만, 기밀 사업 홈은 403")
    void pmoView() throws Exception {
        mockMvc.perform(get("/api/v1/projects").header("X-Dev-User", "yoonsj"))
            .andExpect(jsonPath("$[*].projectId", containsInAnyOrder(1, 2, 3)))
            .andExpect(jsonPath("$[?(@.projectId == 3)].masked").value(true));
        mockMvc.perform(get("/api/v1/projects/1").header("X-Dev-User", "yoonsj")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/projects/3").header("X-Dev-User", "yoonsj")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/me").header("X-Dev-User", "yoonsj"))
            .andExpect(jsonPath("$.roles[0]").value("PMO"));
    }

    @Test
    @DisplayName("시스템 관리자(kangdy): 사업 목록 비어 있음, 사업 홈 403")
    void sysAdminView() throws Exception {
        mockMvc.perform(get("/api/v1/projects").header("X-Dev-User", "kangdy"))
            .andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(get("/api/v1/projects/1").header("X-Dev-User", "kangdy"))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("내 업무(kminj): 시드에서 배정된 미완료 업무가 있음")
    void myWork() throws Exception {
        mockMvc.perform(get("/api/v1/me/work").header("X-Dev-User", "kminj"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.assigned").isNotEmpty());
    }

    @Test
    @DisplayName("참여자 목록(ERP): 퇴사자 한예린은 종료(active=false)로 표시")
    void members() throws Exception {
        mockMvc.perform(get("/api/v1/projects/1/members").header("X-Dev-User", "kminj"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.username == 'hanyr')].active").value(false));
    }
}
