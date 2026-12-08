package com.example.projtrack.project;

import com.example.projtrack.project.controller.ProjectController;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.wbs.domain.Milestone;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.NoSuchElementException;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(ProjectController.class)
@WithMockUser
class ProjectControllerTest {

    @Autowired MockMvc mockMvc;
    @MockitoBean ProjectService projectService;

    @TestConfiguration
    static class TestConfig {
        @Bean
        Clock clock() {
            return Clock.fixed(
                LocalDate.of(2026, 11, 19).atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant(),
                ZoneId.of("Asia/Seoul"));
        }
    }

    // -------------------------------------------------------------------------

    @Test
    @DisplayName("GET /api/v1/projects → 200, 목록 반환")
    void listProjects_returns200() throws Exception {
        Project p = project(1L, "차세대 ERP 구축");
        var signal = new ProjectStatusCalculator.StatusSignal("NORMAL", List.of());
        var data = new ProjectService.ProjectSummaryData(p, 42, 0L, signal, null);
        when(projectService.listProjectSummaries()).thenReturn(List.of(data));

        mockMvc.perform(get("/api/v1/projects"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].projectId").value(1))
            .andExpect(jsonPath("$[0].name").value("차세대 ERP 구축"))
            .andExpect(jsonPath("$[0].progress").value(42))
            .andExpect(jsonPath("$[0].statusSignal.status").value("NORMAL"));
    }

    @Test
    @DisplayName("GET /api/v1/projects/{id} → 200, 사업 홈 반환")
    void getHome_returns200() throws Exception {
        Project p = project(1L, "AI 최적화");
        p.setStatus("CAUTION");
        p.setSummary("AI 기반 공정 최적화");
        var signal = new ProjectStatusCalculator.StatusSignal("CAUTION", List.of("열린 HIGH 이슈"));
        var data = new ProjectService.ProjectHomeData(p, List.of(), 1L, null, signal, 30);
        when(projectService.getHome(1L)).thenReturn(data);

        mockMvc.perform(get("/api/v1/projects/1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("AI 최적화"))
            .andExpect(jsonPath("$.progress").value(30))
            .andExpect(jsonPath("$.statusSignal.status").value("CAUTION"))
            .andExpect(jsonPath("$.openIssueCount").value(1));
    }

    @Test
    @DisplayName("GET /api/v1/projects → 기밀 마스킹 행: masked=true, ID·이름·상태만, 나머지 null")
    void listProjects_maskedRow() throws Exception {
        Project p = project(7L, "가상 기밀 사업");
        p.setPhase("실행");
        var data = ProjectService.ProjectSummaryData.masked(p,
            new ProjectStatusCalculator.StatusSignal("CAUTION", List.of("열린 HIGH 이슈")));
        when(projectService.listProjectSummaries()).thenReturn(List.of(data));

        mockMvc.perform(get("/api/v1/projects"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].projectId").value(7))
            .andExpect(jsonPath("$[0].name").value("가상 기밀 사업"))
            .andExpect(jsonPath("$[0].masked").value(true))
            .andExpect(jsonPath("$[0].statusSignal.status").value("CAUTION"))
            .andExpect(jsonPath("$[0].statusSignal.reasons").isEmpty())
            .andExpect(jsonPath("$[0].type").isEmpty())
            .andExpect(jsonPath("$[0].phase").isEmpty())
            .andExpect(jsonPath("$[0].progress").isEmpty())
            .andExpect(jsonPath("$[0].openIssueCount").isEmpty())
            .andExpect(jsonPath("$[0].nextMilestone").isEmpty());
    }

    @Test
    @DisplayName("GET /api/v1/projects → 일반 행은 masked=false")
    void listProjects_unmaskedFlag() throws Exception {
        var data = new ProjectService.ProjectSummaryData(project(1L, "가상 사업"), 10, 0L,
            new ProjectStatusCalculator.StatusSignal("NORMAL", List.of()), null);
        when(projectService.listProjectSummaries()).thenReturn(List.of(data));

        mockMvc.perform(get("/api/v1/projects"))
            .andExpect(jsonPath("$[0].masked").value(false));
    }

    @Test
    @DisplayName("GET /api/v1/projects → 다음 마일스톤 dDay: 남은 일정은 음수, 지난 일정은 양수 (오늘 2026-11-19)")
    void listProjects_nextMilestoneDDaySign() throws Exception {
        var signal = new ProjectStatusCalculator.StatusSignal("NORMAL", List.of());
        var future = new ProjectService.ProjectSummaryData(project(1L, "가상 사업 A"), 10, 0L, signal,
            milestone("가상 중간 보고", LocalDate.of(2026, 11, 28)));
        var past = new ProjectService.ProjectSummaryData(project(2L, "가상 사업 B"), 10, 0L, signal,
            milestone("가상 착수 보고", LocalDate.of(2026, 11, 10)));
        var today = new ProjectService.ProjectSummaryData(project(3L, "가상 사업 C"), 10, 0L, signal,
            milestone("가상 오늘 보고", LocalDate.of(2026, 11, 19)));
        when(projectService.listProjectSummaries()).thenReturn(List.of(future, past, today));

        mockMvc.perform(get("/api/v1/projects"))
            .andExpect(jsonPath("$[0].nextMilestone.dDay").value(-9))
            .andExpect(jsonPath("$[1].nextMilestone.dDay").value(9))
            .andExpect(jsonPath("$[2].nextMilestone.dDay").value(0));
    }

    @Test
    @DisplayName("GET /api/v1/projects/{id} → 다음 마일스톤 dDay: 남은 일정은 음수")
    void getHome_nextMilestoneDDaySign() throws Exception {
        var signal = new ProjectStatusCalculator.StatusSignal("NORMAL", List.of());
        var data = new ProjectService.ProjectHomeData(project(1L, "가상 사업"), List.of(), 0L,
            milestone("가상 최종 보고", LocalDate.of(2027, 3, 1)), signal, 10);
        when(projectService.getHome(1L)).thenReturn(data);

        mockMvc.perform(get("/api/v1/projects/1"))
            .andExpect(jsonPath("$.nextMilestone.dDay").value(-102));
    }

    @Test
    @DisplayName("GET /api/v1/projects/{id} 권한 없음 → 403 ProblemDetail (500 아님)")
    void getHome_forbidden_returns403() throws Exception {
        when(projectService.getHome(5L)).thenThrow(new AccessDeniedException("사업 접근 권한이 없습니다: 5"));

        mockMvc.perform(get("/api/v1/projects/5"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    @DisplayName("GET /api/v1/projects/999 → 404 (존재하지 않는 사업)")
    void getHome_notFound_returns404() throws Exception {
        when(projectService.getHome(999L))
            .thenThrow(new NoSuchElementException("Project not found: 999"));

        mockMvc.perform(get("/api/v1/projects/999"))
            .andExpect(status().isNotFound());
    }

    // -------------------------------------------------------------------------

    private Project project(Long id, String name) {
        Project p = new Project();
        p.setProjectId(id);
        p.setName(name);
        p.setType("INTERNAL");
        p.setStatus("NORMAL");
        return p;
    }

    private Milestone milestone(String name, LocalDate plannedDate) {
        Milestone m = new Milestone();
        m.setName(name);
        m.setPlannedDate(plannedDate);
        return m;
    }
}
