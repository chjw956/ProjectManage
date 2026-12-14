package com.example.projtrack.history;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.grant.AccessGrantExpiryService;
import com.example.projtrack.auth.grant.ProjectAccessGrant;
import com.example.projtrack.collab.AttachmentService;
import com.example.projtrack.nas.NasFileRegistry;
import com.example.projtrack.nas.NasService;
import com.example.projtrack.project.ProjectService;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.dto.CreateProjectRequest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;

/** 로그 보강 7b: 히스토리 보강·파일 추적·열람 권한 만료 (logging-review.md L-E·L-F·L-G) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class LoggingRecordsTest {

    static Path nasRoot;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) throws IOException {
        nasRoot = Files.createTempDirectory("nas-log");
        r.add("nas.allowed-roots[0]", () -> nasRoot.toString());
    }

    @Autowired ProjectService projectService;
    @Autowired NasService nasService;
    @Autowired NasFileRegistry registry;
    @Autowired AttachmentService attachments;
    @Autowired HistoryRecorder history;
    @Autowired AccessGrantExpiryService expiryService;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    AppUser pm;
    AppUser pmo;
    Project project;

    @BeforeEach
    void setUp() {
        pm = activeUser(em, "lgpm", "D795");
        pmo = user(em, "lgpmo", "D796", false, "ACTIVE", "PMO");
        project = project(em, "가상 기록 점검 사업", "INTERNAL", "NORMAL", "D795");
        member(em, project, pm, "PM");
        em.flush();
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private List<Map<String, Object>> events(Long projectId, String type) {
        return jdbc.queryForList("SELECT summary, importance, author, source, before_state::text AS b, after_state::text AS a, "
            + "after_state->>'path' AS a_path "
            + "FROM timeline_event WHERE project_id = ? AND type = ? ORDER BY event_id", projectId, type);
    }

    private long audits(String action, Long projectId) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = ? AND project_id = ?",
            Long.class, action, projectId);
    }

    @Test
    @DisplayName("사업 등록 → PROJECT_CREATED (중요도 2), 증적 폴더도 FOLDER_CHANGED")
    void projectCreated() throws IOException {
        loginAs(pm);
        Path folder = Files.createDirectories(nasRoot.resolve("created"));
        var created = projectService.createProject(new CreateProjectRequest("가상 신규 사업", "INTERNAL", "계획",
            LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31), "가상 요약", "증적자료", folder.toString()));
        Long id = created.project().getProjectId();

        assertThat(events(id, "PROJECT_CREATED")).singleElement().satisfies(e -> {
            assertThat(e.get("summary")).isEqualTo("사업 등록: 가상 신규 사업");
            assertThat(e.get("importance")).isEqualTo(2);
            assertThat(e.get("author")).isEqualTo(pm.getUsername());
        });
        assertThat(events(id, "FOLDER_CHANGED")).extracting(e -> e.get("summary"))
            .containsExactly("NAS 폴더 추가: 증적자료");
    }

    @Test
    @DisplayName("NAS 폴더 추가·변경·삭제 → FOLDER_CHANGED. 순서만 바꾸면 기록하지 않는다")
    void folderChanged() throws IOException {
        loginAs(pm);
        Long pid = project.getProjectId();
        Path a = Files.createDirectories(nasRoot.resolve("a"));
        Path b = Files.createDirectories(nasRoot.resolve("b"));
        var f = nasService.createFolder(pid, "계약", a.toString(), null);
        nasService.updateFolder(pid, f.folderId(), "계약", a.toString(), null, 5);      // 순서만
        nasService.updateFolder(pid, f.folderId(), "계약서", b.toString(), null, 5);
        nasService.deleteFolder(pid, f.folderId());

        var rows = events(pid, "FOLDER_CHANGED");
        assertThat(rows).extracting(e -> e.get("summary"))
            .containsExactly("NAS 폴더 추가: 계약", "NAS 폴더 변경: 계약서", "NAS 폴더 삭제: 계약서");
        // JSON 문자열에서 찾으면 Windows 경로의 역슬래시가 이스케이프(\\)돼 맞지 않으므로 값을 꺼내 비교한다
        assertThat(rows.get(1).get("a_path")).isEqualTo(b.toString());
        assertThat(rows).allSatisfy(e -> assertThat(e.get("importance")).isEqualTo(1));
    }

    @Test
    @DisplayName("문서 링크 붙이기·떼기 → DOCUMENT_LINKED·UNLINKED (중요도 0)")
    void documentLinked() {
        loginAs(pm);
        Long pid = project.getProjectId();
        Long taskId = jdbc.queryForObject("INSERT INTO task (project_id, name, status, progress, sort_order, created_by, updated_by) "
            + "VALUES (?, '가상 업무', 'PENDING', 0, 1, 't', 't') RETURNING task_id", Long.class, pid);
        var doc = attachments.add(pid, "TASK", taskId, "가상 설계서", "URL", "https://wiki.example.internal/doc/1");
        attachments.remove(pid, "TASK", taskId, doc.documentId());

        assertThat(events(pid, "DOCUMENT_LINKED")).singleElement().satisfies(e -> {
            assertThat(e.get("summary")).isEqualTo("문서 첨부: 가상 설계서 → 가상 업무");
            assertThat(e.get("importance")).isEqualTo(0);
        });
        assertThat(events(pid, "DOCUMENT_UNLINKED")).singleElement()
            .satisfies(e -> assertThat(e.get("summary")).isEqualTo("문서 첨부 해제: 가상 설계서 → 가상 업무"));
    }

    @Test
    @DisplayName("파일 내려받기: 참여자 일반 사업은 기록 없음, PMO(비참여)는 매번 DOWNLOAD")
    void downloadNormal() throws IOException {
        Path file = Files.writeString(nasRoot.resolve("plan.txt"), "가상");
        String key = registry.register(project.getProjectId(), file);

        loginAs(pm);
        nasService.openFileForRead(key);
        assertThat(audits("DOWNLOAD", project.getProjectId())).isZero();

        loginAs(pmo);
        nasService.openFileForRead(key);
        nasService.openFileForRead(key);
        assertThat(audits("DOWNLOAD", project.getProjectId())).isEqualTo(2);
        String detail = jdbc.queryForObject("SELECT detail::text FROM audit_log WHERE action = 'DOWNLOAD' LIMIT 1", String.class);
        assertThat(detail).contains("plan.txt").doesNotContain(nasRoot.toString());
    }

    @Test
    @DisplayName("기밀 사업은 참여자 내려받기도 DOWNLOAD")
    void downloadSecret() throws IOException {
        Project secret = project(em, "가상 기밀 기록 사업", "INTERNAL", "SECRET", "D795");
        member(em, secret, pm, "PM");
        em.flush();
        String key = registry.register(secret.getProjectId(), Files.writeString(nasRoot.resolve("s.txt"), "가상"));
        loginAs(pm);
        nasService.openFileForRead(key);
        assertThat(jdbc.queryForObject("SELECT basis FROM audit_log WHERE action = 'DOWNLOAD' AND project_id = ?",
            String.class, secret.getProjectId())).isEqualTo("MEMBER");
    }

    @Test
    @DisplayName("OnlyOffice 저장 기록: 작성자 = 편집자, 출처 AUTO, 중요도 0")
    void fileSavedBy() {
        history.recordBy(project.getProjectId(), "FILE_SAVED", "문서 저장: 계약서.xlsx", null, "FILE", null,
            "kminj,parkth", HistoryRecorder.IMPORTANCE_ROUTINE);
        assertThat(events(project.getProjectId(), "FILE_SAVED")).singleElement().satisfies(e -> {
            assertThat(e.get("author")).isEqualTo("kminj,parkth");
            assertThat(e.get("source")).isEqualTo("AUTO");
            assertThat(e.get("importance")).isEqualTo(0);
        });
    }

    @Test
    @DisplayName("만료된 열람 권한은 ACCESS_EXPIRED 1회 (다시 돌려도 중복 없음, 회수·유효 건 제외)")
    void grantExpired() {
        Project secret = project(em, "가상 기밀 만료 사업", "INTERNAL", "SECRET", "D795");
        ProjectAccessGrant expired = grant(secret, "APPROVED", OffsetDateTime.now().minusDays(1));
        grant(secret, "APPROVED", OffsetDateTime.now().plusDays(3));
        grant(secret, "REVOKED", OffsetDateTime.now().minusDays(2));
        em.flush();

        assertThat(expiryService.recordExpired()).isEqualTo(1);
        assertThat(expiryService.recordExpired()).isZero();
        String detail = jdbc.queryForObject(
            "SELECT detail::text FROM audit_log WHERE action = 'ACCESS_EXPIRED' AND project_id = ?", String.class, secret.getProjectId());
        assertThat(detail).contains("\"grantId\": " + expired.getGrantId()).contains(pmo.getUsername());
        assertThat(jdbc.queryForObject("SELECT actor_username FROM audit_log WHERE action = 'ACCESS_EXPIRED' AND project_id = ?",
            String.class, secret.getProjectId())).isEqualTo("system");
    }

    private ProjectAccessGrant grant(Project p, String status, OffsetDateTime expiresAt) {
        ProjectAccessGrant g = new ProjectAccessGrant();
        g.setProjectId(p.getProjectId());
        g.setGranteeUserId(pmo.getUserId());
        g.setRequestedReason("가상 점검");
        g.setRequestedDays(7);
        g.setStatus(status);
        g.setDecidedBy(pm.getUserId());
        g.setDecidedAt(expiresAt.minusDays(7));
        g.setExpiresAt(expiresAt);
        em.persist(g);
        return g;
    }
}
