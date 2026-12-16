package com.example.projtrack.wa;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** WA 연동이 꺼져 있을 때 (기본 {@code wa.client=none}): 현황은 enabled=false, 쓰기·목록은 409 OFF */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class WaOffApiTest {

    @Autowired MockMvc mvc;
    @PersistenceContext EntityManager em;

    @Test
    @DisplayName("꺼져 있으면 현황 enabled=false·버튼 없음, 등록·목록·가져오기는 409 OFF")
    void off() throws Exception {
        Project p = project(em, "가상 꺼짐 사업", "INTERNAL", "NORMAL", "D885");
        AppUser pm = activeUser(em, "woffpm", "D885");
        member(em, p, pm, "PM");

        mvc.perform(get("/api/v1/projects/{id}/wa/status", p.getProjectId()).with(user(pm.getUsername())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false))
            .andExpect(jsonPath("$.canManageCards").value(false)).andExpect(jsonPath("$.canSync").value(false));
        mvc.perform(post("/api/v1/projects/{id}/wa/cards", p.getProjectId()).with(user(pm.getUsername())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"last4\":\"1111\",\"holderName\":\"가상 공용\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.reason").value("OFF"));
        mvc.perform(get("/api/v1/projects/{id}/wa/transactions", p.getProjectId()).with(user(pm.getUsername())))
            .andExpect(status().isConflict());
        mvc.perform(post("/api/v1/projects/{id}/wa/sync", p.getProjectId()).with(user(pm.getUsername())).with(csrf()))
            .andExpect(status().isConflict());
    }
}
