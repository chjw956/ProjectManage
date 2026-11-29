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
    @Autowired DocumentSessions sessions;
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
    @DisplayName("stream: 로그인도 토큰도 없음 → 401 + 로그인 요청(WWW-Authenticate), 브라우저가 자격 증명을 다시 보낼 수 있게")
    void streamAnonymous() throws Exception {
        mockMvc.perform(get("/api/files/stream").param("key", key))
            .andExpect(status().isUnauthorized())
            .andExpect(header().exists("WWW-Authenticate"));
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

    @Test
    @DisplayName("공격 재현: 내 파일의 설정 토큰으로 기밀 사업 파일 스트리밍 → 403")
    void configTokenCannotStreamOtherProjectFile() throws Exception {
        // 기밀 사업 파일 (pm은 참여하지 않음)
        Project secret = AuthFixture.project(em, "가상 기밀 사업", "INTERNAL", "SECRET", "D100");
        Path secretFile = Files.writeString(Files.createTempFile(nasRoot, "secret", ".docx"), "TOP-SECRET");
        String secretKey = registry.register(secret.getProjectId(), secretFile);

        // 내 파일의 설정 토큰을 정상 발급받는다
        String body = mockMvc.perform(get("/api/v1/onlyoffice/config").param("key", key).with(user(pm.getUsername())))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String configToken = objectMapper.readTree(body).get("token").asString();

        // 그 토큰으로 다른 키(기밀) 요청 → 거부
        mockMvc.perform(get("/api/files/stream").param("key", secretKey).header("Authorization", "Bearer " + configToken))
            .andExpect(status().isForbidden());
        // 같은 키라도 설정 토큰은 문서 서버 다운로드용이 아니므로 거부 (최상위 url 없음)
        mockMvc.perform(get("/api/files/stream").param("key", key).header("Authorization", "Bearer " + configToken))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("stream: url의 key가 요청 키로 '시작'만 하는 토큰 → 403 (정확히 일치해야 함)")
    void streamTokenKeyPrefixRejected() throws Exception {
        String token = jwt.sign(Map.of("url", "http://be.internal:8080/api/files/stream?key=" + key + "-extra")).orElseThrow();
        mockMvc.perform(get("/api/files/stream").param("key", key).header("Authorization", "Bearer " + token))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("stream: 위조 토큰이면 키 존재 여부와 관계없이 403 (없는 키도 404가 아님)")
    void streamForgedTokenDoesNotRevealKeys() throws Exception {
        mockMvc.perform(get("/api/files/stream").param("key", "no-such-key").header("Authorization", "Bearer junk"))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/files/stream").param("key", key).header("Authorization", "Bearer junk"))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("stream: 만료된 문서 서버 토큰 → 403")
    void streamExpiredToken() throws Exception {
        long past = java.time.Instant.now().getEpochSecond() - 10;
        String token = jwt.sign(Map.of("url", "http://be.internal:8080/api/files/stream?key=" + key, "exp", past))
            .orElseThrow();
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
        assertThat(jwt.verify(token)).hasValueSatisfying(c -> {
            assertThat(((Map<?, ?>) c.get("editorConfig")).get("mode")).isEqualTo("view");
            // 설정 토큰도 만료가 있다 (8시간)
            long ttl = ((Number) c.get("exp")).longValue() - ((Number) c.get("iat")).longValue();
            assertThat(ttl).isEqualTo(OnlyOfficeService.CONFIG_TOKEN_TTL.toSeconds());
        });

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
        String token = jwt.sign(Map.of("key", sessions.keyFor(file), "status", 2, "url", "http://evil.example/x")).orElseThrow();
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
        String token = jwt.sign(Map.of("key", sessions.keyFor(file), "status", 2, "url", url.toString())).orElseThrow();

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
        String token = jwt.sign(Map.of("payload", Map.of("key", sessions.keyFor(file), "status", 2, "url", url.toString()))).orElseThrow();

        mockMvc.perform(post("/api/v1/onlyoffice/callback").param("key", key)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"" + key + "\",\"status\":2}"))
            .andExpect(jsonPath("$.error").value(0));
        assertThat(Files.readString(file)).isEqualTo("edited2");
    }

    @Test
    @DisplayName("config: 한국어(ko, ko-KR), 사용자 이름, 강제 저장 켜짐 — 모두 서명된 토큰 안에 있음")
    void configKoreanUserForcesave() throws Exception {
        String body = mockMvc.perform(get("/api/v1/onlyoffice/config").param("key", key).param("mode", "edit")
                .with(user(pm.getUsername())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.editorConfig.lang").value("ko"))
            .andExpect(jsonPath("$.editorConfig.region").value("ko-KR"))
            .andExpect(jsonPath("$.editorConfig.user.id").value(pm.getUsername()))
            .andExpect(jsonPath("$.editorConfig.user.name").value(pm.getDisplayName()))
            .andExpect(jsonPath("$.editorConfig.customization.forcesave").value(true))
            .andReturn().getResponse().getContentAsString();
        var claims = jwt.verify(objectMapper.readTree(body).get("token").asString()).orElseThrow();
        var editor = (Map<?, ?>) claims.get("editorConfig");
        assertThat(editor.get("lang")).isEqualTo("ko");
        assertThat(((Map<?, ?>) editor.get("user")).get("name")).isEqualTo(pm.getDisplayName());
        assertThat(((Map<?, ?>) editor.get("customization")).get("forcesave")).isEqualTo(true);
    }

    @Test
    @DisplayName("config: document.key는 파일 키가 아닌 세션 키, 같은 파일을 연 두 사람은 같은 키 (공동 편집)")
    void configSessionKeyShared() throws Exception {
        String a = mockMvc.perform(get("/api/v1/onlyoffice/config").param("key", key).param("mode", "edit")
                .with(user(pm.getUsername()))).andReturn().getResponse().getContentAsString();
        String b = mockMvc.perform(get("/api/v1/onlyoffice/config").param("key", key)
                .with(user(approver.getUsername()))).andReturn().getResponse().getContentAsString();
        String keyA = objectMapper.readTree(a).get("document").get("key").asString();
        String keyB = objectMapper.readTree(b).get("document").get("key").asString();

        assertThat(keyA).isNotEqualTo(key).isEqualTo(keyB).isEqualTo(sessions.keyFor(file));
    }

    @Test
    @DisplayName("callback: 강제 저장(status 6) → 즉시 저장, 세션 유지 / 최종 저장(status 2) → 저장 후 세션 종료, 다음엔 새 키")
    void forcesaveThenFinalSave() throws Exception {
        String docKey = sessions.keyFor(file, true);    // 편집 세션
        URI url1 = URI.create("http://oo.internal:8081/cache/files/force.docx");
        URI url2 = URI.create("http://oo.internal:8081/cache/files/final.docx");
        when(downloader.download(url1)).thenReturn("forced".getBytes());
        when(downloader.download(url2)).thenReturn("final".getBytes());

        postCallback(Map.of("key", docKey, "status", 6, "url", url1.toString()), 0);
        assertThat(Files.readString(file)).isEqualTo("forced");
        // 강제 저장으로 파일이 바뀌어도 편집 세션 동안은 같은 키 (읽기로 들어온 사람도 같은 세션)
        assertThat(sessions.keyFor(file)).isEqualTo(docKey);

        postCallback(Map.of("key", docKey, "status", 2, "url", url2.toString()), 0);
        assertThat(Files.readString(file)).isEqualTo("final");
        assertThat(sessions.keyFor(file)).isNotEqualTo(docKey);
    }

    @Test
    @DisplayName("callback: 변경 없이 닫음(status 4) → 다운로드 없이 세션 종료")
    void closedWithoutChanges() throws Exception {
        String docKey = sessions.keyFor(file);
        postCallback(Map.of("key", docKey, "status", 4), 0);
        verify(downloader, never()).download(any());
        assertThat(sessions.keyFor(file)).isNotEqualTo(docKey);
    }

    @Test
    @DisplayName("callback: 끝난 세션의 키로 온 저장 → error 1, 파일 그대로")
    void staleSessionKeyRejected() throws Exception {
        String oldKey = sessions.keyFor(file);
        postCallback(Map.of("key", oldKey, "status", 4), 0);
        sessions.keyFor(file);   // 새 세션 시작

        postCallback(Map.of("key", oldKey, "status", 2, "url", "http://oo.internal:8081/cache/x"), 1);
        verify(downloader, never()).download(any());
        assertThat(Files.readString(file)).isEqualTo("original");
    }

    @Test
    @DisplayName("files: 응답에 NAS 전체 경로(path) 포함")
    void listFilesIncludesPath() {
        AuthFixture.loginAs(pm);
        Project p = em.find(Project.class, registry.resolve(key).projectId());
        var folder = new com.example.projtrack.nas.domain.ProjectFolder();
        folder.setProject(p);
        folder.setLabel("가상 폴더");
        folder.setNasPath(nasRoot.toString());
        em.persist(folder);
        em.flush();

        var files = nasService.listFiles(p.getProjectId(), folder.getFolderId());

        assertThat(files).filteredOn(f -> f.name().equals(file.getFileName().toString()))
            .singleElement().satisfies(f -> assertThat(f.path()).isEqualTo(file.toString()));
    }

    @Test
    @DisplayName("callback: 저장본 다운로드 실패(시간 초과 등) → 500이 아닌 error 1, 파일 그대로, 세션 유지")
    void downloadFailureReturnsError1() throws Exception {
        String docKey = sessions.keyFor(file, true);
        URI url = URI.create("http://oo.internal:8081/cache/files/gone.docx");
        when(downloader.download(url)).thenThrow(new org.springframework.web.client.ResourceAccessException("timeout"));

        postCallback(Map.of("key", docKey, "status", 2, "url", url.toString()), 1);

        assertThat(Files.readString(file)).isEqualTo("original");
        assertThat(sessions.isActive(file, docKey)).isTrue();
    }

    private void postCallback(Map<String, Object> claims, int expectedError) throws Exception {
        String token = jwt.sign(claims).orElseThrow();
        mockMvc.perform(post("/api/v1/onlyoffice/callback").param("key", key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + token + "\"}"))
            .andExpect(jsonPath("$.error").value(expectedError));
    }

    @Test
    @DisplayName("callback: 저장 외 상태(1=편집 중) → error 0, 다운로드 없음")
    void callbackOtherStatus() throws Exception {
        String token = jwt.sign(Map.of("key", sessions.keyFor(file), "status", 1)).orElseThrow();
        mockMvc.perform(post("/api/v1/onlyoffice/callback").param("key", key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + token + "\"}"))
            .andExpect(jsonPath("$.error").value(0));
        verify(downloader, never()).download(any());
    }
}
