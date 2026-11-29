package com.example.projtrack.auth;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.support.AuthFixture;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * local 외 프로필(기본 프로필)에서는 X-Dev-User 헤더가 아무 효과가 없어야 한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class DevUserHeaderIgnoredTest {

    @Autowired MockMvc mockMvc;
    @PersistenceContext EntityManager em;

    @Test
    @DisplayName("인증 없이 X-Dev-User만 보내면 → 401 (헤더로 로그인되지 않음)")
    void headerAloneIsUnauthorized() throws Exception {
        AppUser target = AuthFixture.activeUser(em, "target", "D100");

        mockMvc.perform(get("/api/v1/me").header("X-Dev-User", target.getUsername()))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/projects").header("X-Dev-User", target.getUsername()))
            .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("인증된 사용자 + 다른 사람의 X-Dev-User → 인증된 사용자 그대로")
    void headerDoesNotSwitchUser() throws Exception {
        AppUser real = AuthFixture.activeUser(em, "real", "D100");
        AppUser other = AuthFixture.activeUser(em, "other", "D100");

        mockMvc.perform(get("/api/v1/me")
                .with(user(real.getUsername()))
                .header("X-Dev-User", other.getUsername()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.username").value(real.getUsername()));
    }
}
