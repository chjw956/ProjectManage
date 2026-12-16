package com.example.projtrack.docqa.web;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.project.domain.Project;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static com.example.projtrack.support.AuthFixture.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 색인이 꺼져 있을 때 (기본값, 결정 T-1): 묻기·다시 색인은 409(OFF), 현황은 200 + reasonDisabled OFF */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class DocQaDisabledTest {

    @Autowired MockMvc mvc;
    @PersistenceContext EntityManager em;

    @Test
    @DisplayName("꺼져 있으면 409 OFF, 현황은 OFF로 알린다")
    void disabled() throws Exception {
        Project p = project(em, "가상 꺼진 챗봇 사업", "INTERNAL", "NORMAL", "D781");
        AppUser pm = activeUser(em, "dpm", "D781");
        member(em, p, pm, "PM");

        mvc.perform(post("/api/v1/projects/{id}/docqa/ask", p.getProjectId()).with(user(pm.getUsername())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\": \"검수조서\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.reason").value("OFF"));
        mvc.perform(post("/api/v1/projects/{id}/docqa/reindex", p.getProjectId()).with(user(pm.getUsername())).with(csrf()))
            .andExpect(status().isConflict());
        mvc.perform(get("/api/v1/projects/{id}/docqa/status", p.getProjectId()).with(user(pm.getUsername())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.enabled").value(false))
            .andExpect(jsonPath("$.reasonDisabled").value("OFF"));

        AppUser outsider = activeUser(em, "dout", "D782");
        mvc.perform(post("/api/v1/projects/{id}/docqa/ask", p.getProjectId()).with(user(outsider.getUsername())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\": \"검수조서\"}"))
            .andExpect(status().isForbidden());   // 권한 검사가 먼저
    }
}
