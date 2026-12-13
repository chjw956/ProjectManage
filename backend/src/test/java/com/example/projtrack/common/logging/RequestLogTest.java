package com.example.projtrack.common.logging;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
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

import static com.example.projtrack.support.AuthFixture.activeUser;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 요청 ID·스프링 요청 오류 상태 (logging-review.md L-A·L-B) */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class RequestLogTest {

    @Autowired MockMvc mvc;
    @PersistenceContext EntityManager em;

    @Test
    @DisplayName("응답마다 X-Request-Id. 안전한 형식이면 받은 값을 이어 쓰고, 아니면 새로 만든다")
    void requestId() throws Exception {
        AppUser u = activeUser(em, "rlog", "D793");
        em.flush();
        mvc.perform(get("/api/v1/me").with(user(u.getUsername())))
            .andExpect(status().isOk())
            .andExpect(header().string("X-Request-Id", matchesPattern("[0-9a-f-]{13}")));
        mvc.perform(get("/api/v1/me").with(user(u.getUsername())).header("X-Request-Id", "hub-0001-abcd"))
            .andExpect(header().string("X-Request-Id", "hub-0001-abcd"));
        mvc.perform(get("/api/v1/me").with(user(u.getUsername())).header("X-Request-Id", "bad id\nwith newline"))
            .andExpect(header().string("X-Request-Id", matchesPattern("[0-9a-f-]{13}")));
        // 인증 실패 응답에도 붙는다 (보안 체인보다 먼저 돈다)
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized())
            .andExpect(header().exists("X-Request-Id"));
    }

    @Test
    @DisplayName("경로 변수 형식 오류는 500이 아니라 400")
    void typeMismatchIs400() throws Exception {
        AppUser u = activeUser(em, "rlog2", "D793");
        em.flush();
        mvc.perform(get("/api/v1/projects/not-a-number").with(user(u.getUsername())))
            .andExpect(status().isBadRequest());
    }
}
