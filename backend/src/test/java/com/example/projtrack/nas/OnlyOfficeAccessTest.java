package com.example.projtrack.nas;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.support.AuthFixture;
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
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 파일 키 권한 우회 차단 + OnlyOffice JWT (기본 프로필 = 운영과 같은 보안 설정).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class OnlyOfficeAccessTest {

    static final String SECRET = "it-secret-0123456789-abcdefghijklmnopqrst";
    static Path nasRoot;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) throws IOException {
        nasRoot = Files.createTempDirectory("nas-it");
        r.add("nas.allowed-roots[0]", () -> nasRoot.toString());
        r.add("onlyoffice.jwt-secret", () -> SECRET);
        r.add("onlyoffice.server-url", () -> "http://oo.internal:8081");
        r.add("onlyoffice.callback-host", () -> "http://be.internal:8080");
    }

    @Autowired MockMvc mockMvc;
    @Autowired NasFileRegistry registry;
    @Autowired NasService nasService;
    @Autowired OnlyOfficeService onlyOfficeService;
    @Autowired OnlyOfficeJwt jwt;
    @Autowired ObjectMapper objectMapper;
    @MockitoBean DocumentDownloader downloader;
    @PersistenceContext EntityManager em;

    AppUser pm, approver, outsider;
    Path file;
    String key;

    @BeforeEach
    void setUp() throws IOException {
        Project p = AuthFixture.project(em, "가상 문서 사업", "INTERNAL", "NORMAL", "D100");
        pm = AuthFixture.activeUser(em, "pm", "D100");
        approver = AuthFixture.activeUser(em, "approver", "D100");
        outsider = AuthFixture.activeUser(em, "outsider", "D900");
        AuthFixture.member(em, p, pm, "PM");
        AuthFixture.member(em, p, approver, "APPROVER");

        file = Files.writeString(Files.createTempFile(nasRoot, "doc", ".docx"), "original");
        key = registry.register(p.getProjectId(), file);
    }

    @AfterEach
    void tearDown() {
        AuthFixture.logout();
    }

    // ----------------------------------------------------------------- 브라우저 스트리밍

    @Test
    @DisplayName("stream: 참여자 → 200, 파일 내용")
    void streamMember() throws Exception {
        mockMvc.perform(get("/api/files/stream").param("key", key).with(user(pm.getUsername())))
            .andExpect(status().isOk())
            .andExpect(content().string("original"));
    }

    @Test
    @DisplayName("stream: 키를 알아도 비참여자 → 403")
    void streamOutsider() throws Exception {
        mockMvc.perform(get("/api/files/stream").param("key", key).with(user(outsider.getUsername())))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("stream: 로그인도 토큰도 없음 → 403")
    void streamAnonymous() throws Exception {
        mockMvc.perform(get("/api/files/stream").param("key", key))
            .andExpect(status().isForbidden());
    }

    // ----------------------------------------------------------------- 문서 서버 다운로드

    @Test
    @DisplayName("stream: 문서 서버 + 유효 JWT → 200")
    void streamDocumentServer() throws Exception {
        String token = jwt.sign(Map.of("payload", Map.of("url", "http://be.internal:8080/api/files/stream?key=" + key)))
            .orElseThrow();
        mockMvc.perform(get("/api/files/stream").param("key", key).header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(content().string("original"));
    }

    @Test
    @DisplayName("stream: 위조 JWT → 403 (사용자 권한으로 넘어가지 않음)")
    void streamForgedToken() throws Exception {
        mockMvc.perform(get("/api/files/stream").param("key", key)
                .header("Authorization", "Bearer aaa.bbb.ccc").with(user(pm.getUsername())))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("stream: 다른 파일 키용 JWT → 403")
    void streamTokenForOtherKey() throws Exception {
        String token = jwt.sign(Map.of("url", "http://be.internal:8080/api/files/stream?key=other-key")).orElseThrow();
        mockMvc.perform(get("/api/files/stream").param("key", key).header("Authorization", "Bearer " + token))
            .andExpect(status().isForbidden());
    }

    // ----------------------------------------------------------------- 에디터 설정

    @Test
    @DisplayName("config: APPROVER view → 200 + token(mode=view 서명) / edit → 403")
    void configModes() throws Exception {
        String body = mockMvc.perform(get("/api/v1/onlyoffice/config").param("key", key).param("mode", "view")
                .with(user(approver.getUsername())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.editorConfig.mode").value("view"))
            .andReturn().getResponse().getContentAsString();
        String token = objectMapper.readTree(body).get("token").asString();
        assertThat(jwt.verify(token)).hasValueSatisfying(c ->
            assertThat(((Map<?, ?>) c.get("editorConfig")).get("mode")).isEqualTo("view"));

        mockMvc.perform(get("/api/v1/onlyoffice/config").param("key", key).param("mode", "edit")
                .with(user(approver.getUsername())))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("config: PM edit → 200 / 비참여자 view → 403 / 잘못된 mode → 400")
    void configAccess() throws Exception {
        mockMvc.perform(get("/api/v1/onlyoffice/config").param("key", key).param("mode", "edit")
                .with(user(pm.getUsername())))
            .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/onlyoffice/config").param("key", key).with(user(outsider.getUsername())))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/onlyoffice/config").param("key", key).param("mode", "admin")
                .with(user(pm.getUsername())))
            .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("listFiles·openFileForRead: 서비스 계층에서도 비참여자 거부")
    void serviceLevelDenied() {
        AuthFixture.loginAs(outsider);
        assertThatThrownBy(() -> nasService.openFileForRead(key)).isInstanceOf(AccessDeniedException.class);
    }

    // ----------------------------------------------------------------- 저장 콜백

    @Test
    @DisplayName("callback: 서명 없는 본문 → error 1, 파일·다운로드 없음")
    void callbackUnsigned() throws Exception {
        mockMvc.perform(post("/api/v1/onlyoffice/callback").param("key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"key\":\"" + key + "\",\"status\":2,\"url\":\"http://oo.internal:8081/cache/x\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.error").value(1));
        verify(downloader, never()).download(any());
        assertThat(Files.readString(file)).isEqualTo("original");
    }

    @Test
    @DisplayName("callback: 다른 키로 서명된 토큰 → error 1")
    void callbackKeyMismatch() throws Exception {
        String token = jwt.sign(Map.of("key", "other", "status", 2, "url", "http://oo.internal:8081/cache/x")).orElseThrow();
        mockMvc.perform(post("/api/v1/onlyoffice/callback").param("key", key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + token + "\"}"))
            .andExpect(jsonPath("$.error").value(1));
        verify(downloader, never()).download(any());
    }

    @Test
    @DisplayName("callback: 허용 외 호스트의 다운로드 URL → error 1 (SSRF 차단)")
    void callbackDisallowedHost() throws Exception {
        String token = jwt.sign(Map.of("key", key, "status", 2, "url", "http://evil.example/x")).orElseThrow();
        mockMvc.perform(post("/api/v1/onlyoffice/callback").param("key", key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + token + "\"}"))
            .andExpect(jsonPath("$.error").value(1));
        verify(downloader, never()).download(any());
    }

    @Test
    @DisplayName("callback: 본문 token 서명 정상 → 서명된 url로 받아 저장, error 0")
    void callbackValidBodyToken() throws Exception {
        URI url = URI.create("http://oo.internal:8081/cache/files/saved.docx");
        when(downloader.download(url)).thenReturn("edited".getBytes());
        String token = jwt.sign(Map.of("key", key, "status", 2, "url", url.toString())).orElseThrow();

        // 본문의 서명되지 않은 url은 무시되어야 한다
        mockMvc.perform(post("/api/v1/onlyoffice/callback").param("key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\",\"url\":\"http://evil.example/x\",\"status\":2}"))
            .andExpect(jsonPath("$.error").value(0));
        assertThat(Files.readString(file)).isEqualTo("edited");
    }

    @Test
    @DisplayName("callback: Authorization 헤더 토큰({payload}) 정상 → 저장")
    void callbackValidHeaderToken() throws Exception {
        URI url = URI.create("http://oo.internal:8081/cache/files/saved2.docx");
        when(downloader.download(url)).thenReturn("edited2".getBytes());
        String token = jwt.sign(Map.of("payload", Map.of("key", key, "status", 2, "url", url.toString()))).orElseThrow();

        mockMvc.perform(post("/api/v1/onlyoffice/callback").param("key", key)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"" + key + "\",\"status\":2}"))
            .andExpect(jsonPath("$.error").value(0));
        assertThat(Files.readString(file)).isEqualTo("edited2");
    }

    @Test
    @DisplayName("callback: 저장 외 상태(1=편집 중) → error 0, 다운로드 없음")
    void callbackOtherStatus() throws Exception {
        String token = jwt.sign(Map.of("key", key, "status", 1)).orElseThrow();
        mockMvc.perform(post("/api/v1/onlyoffice/callback").param("key", key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + token + "\"}"))
            .andExpect(jsonPath("$.error").value(0));
        verify(downloader, never()).download(any());
    }
}
