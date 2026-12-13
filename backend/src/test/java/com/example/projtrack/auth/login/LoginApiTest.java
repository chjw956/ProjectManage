package com.example.projtrack.auth.login;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import static com.example.projtrack.support.AuthFixture.newUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 로그인 API (pilot-auth-deploy.md A-1~A-3·A-6). 가짜 디렉터리(auth.mode=fake)로 실제 쿠키·CSRF 흐름을 검사한다 */
@SpringBootTest(properties = {
    "auth.mode=fake",
    "auth.fake-users.lg-kim=pw-kim",
    "auth.fake-users.lg-lock=pw-lock",
    "auth.fake-users.lg-ret=pw-ret",
    "auth.fake-users.lg-ghost=pw-ghost",
    "auth.fake-users.lg-out=pw-out",
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class LoginApiTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    @BeforeEach
    void setUp() {
        persist("lg-kim", "ACTIVE");
        persist("lg-lock", "ACTIVE");
        persist("lg-ret", "RETIRED");
        persist("lg-out", "ACTIVE");
        em.flush();
    }

    private void persist(String username, String status) {
        AppUser u = newUser(username, "D798", false, status);
        u.setUsername(username);
        em.persist(u);
    }

    /** 화면처럼: 먼저 GET으로 XSRF-TOKEN 쿠키를 받는다 */
    private Cookie xsrf() throws Exception {
        Cookie c = mvc.perform(get("/api/auth/config")).andReturn().getResponse().getCookie("XSRF-TOKEN");
        assertThat(c).as("XSRF-TOKEN 쿠키").isNotNull();
        return c;
    }

    private MvcResult login(String username, String password, int expected) throws Exception {
        Cookie c = xsrf();
        return mvc.perform(post("/api/auth/login").cookie(c).header("X-XSRF-TOKEN", c.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
            .andExpect(status().is(expected)).andReturn();
    }

    private long audits(String action, String username) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = ? AND actor_username = ?",
            Long.class, action, username);
    }

    @Test
    @DisplayName("로그인 방식은 form, 로그인하면 세션으로 API를 쓴다. 감사 로그 LOGIN")
    void loginAndUseSession() throws Exception {
        mvc.perform(get("/api/auth/config")).andExpect(jsonPath("$.mode").value("form"));
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());

        MockHttpSession session = (MockHttpSession) login(" CORP\\\\lg-kim ", "pw-kim", 204).getRequest().getSession(false);   // JSON 안의 역슬래시
        assertThat(session).isNotNull();
        mvc.perform(get("/api/v1/me").session(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.username").value("lg-kim"));
        assertThat(audits("LOGIN", "lg-kim")).isEqualTo(1);
    }

    @Test
    @DisplayName("비밀번호가 틀리면 401, 5번 틀리면 맞는 비밀번호도 거부(잠금). 감사 로그 LOGIN_FAILED")
    void wrongPasswordAndLock() throws Exception {
        for (int i = 0; i < 5; i++) {
            MvcResult r = login("lg-lock", "nope", 401);
            assertThat(r.getResponse().getContentAsString()).contains("아이디 또는 비밀번호가 맞지 않습니다");
        }
        login("lg-lock", "pw-lock", 401);
        assertThat(jdbc.queryForList("SELECT detail->>'reason' AS r FROM audit_log WHERE action = 'LOGIN_FAILED' "
            + "AND actor_username = 'lg-lock' ORDER BY audit_id", String.class))
            .containsExactly("BAD_CREDENTIALS", "BAD_CREDENTIALS", "BAD_CREDENTIALS", "BAD_CREDENTIALS", "BAD_CREDENTIALS", "LOCKED");
        assertThat(jdbc.queryForObject("SELECT detail::text FROM audit_log WHERE action = 'LOGIN_FAILED' AND actor_username = 'lg-lock' LIMIT 1",
            String.class)).doesNotContain("nope");
    }

    @Test
    @DisplayName("AD는 맞지만 퇴사·미등록 계정은 403 + DENIED")
    void notAllowed() throws Exception {
        login("lg-ret", "pw-ret", 403);
        login("lg-ghost", "pw-ghost", 403);
        assertThat(audits("DENIED", "lg-ret")).isEqualTo(1);
        assertThat(audits("DENIED", "lg-ghost")).isEqualTo(1);
        assertThat(audits("LOGIN", "lg-ret")).isZero();
    }

    @Test
    @DisplayName("CSRF 토큰 없는 쓰기는 403. 로그아웃하면 세션이 끝나고 LOGOUT")
    void csrfAndLogout() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"lg-out\",\"password\":\"pw-out\"}"))
            .andExpect(status().isForbidden());

        MockHttpSession session = (MockHttpSession) login("lg-out", "pw-out", 204).getRequest().getSession(false);
        mvc.perform(post("/api/auth/logout").session(session)).andExpect(status().isForbidden());   // 토큰 없음

        Cookie c = xsrf();
        mvc.perform(post("/api/auth/logout").session(session).cookie(c).header("X-XSRF-TOKEN", c.getValue()))
            .andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
        assertThat(audits("LOGOUT", "lg-out")).isEqualTo(1);
    }

    @Test
    @DisplayName("계정 이름 정리: 도메인 앞뒤·공백·제어 문자")
    void normalize() {
        assertThat(LoginService.normalize("  CORP\\kminj ")).isEqualTo("kminj");
        assertThat(LoginService.normalize("kminj@corp.example.internal")).isEqualTo("kminj");
        assertThat(LoginService.normalize("km\ninj")).isEqualTo("kminj");
        assertThat(LoginService.normalize(null)).isEmpty();
    }
}
