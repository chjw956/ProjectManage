package com.example.projtrack.docqa.index;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.docqa.event.DocSourceChangedEvent;
import com.example.projtrack.nas.domain.ProjectFolder;
import com.example.projtrack.project.ProjectManageService;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.dto.UpdateProjectRequest;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 본문 색인 파이프라인 (slice-evidence-qa.md §A·§D, 결정 Q-3·Q-4·Q-5, R-2·R-3). 모든 파일·내용은 가상이다.
 */
@SpringBootTest(properties = {
    "docqa.enabled=true",
    "docqa.async=false",
    "docqa.index.cron=-",
    "docqa.index.poll-delay=1h",
    "docqa.index.max-files-per-project=5",
    "docqa.index.max-file-mb=1",
})
@Import(TestcontainersConfiguration.class)
@Transactional
class DocIndexServiceTest {

    static Path nasRoot;

    @DynamicPropertySource
    static void nas(DynamicPropertyRegistry r) throws IOException {
        nasRoot = Files.createTempDirectory("nas-docqa");
        r.add("nas.allowed-roots[0]", () -> nasRoot.toString());
    }

    @Autowired DocIndexService service;
    @Autowired DocIndexListener listener;
    @Autowired ProjectManageService manage;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    Project p;
    ProjectFolder folder;
    Path dir;
    AppUser pm;

    @BeforeEach
    void setUp() throws IOException {
        jdbc.update("INSERT INTO dept (dept_code, dept_name, created_by, updated_by) VALUES ('D761', '가상 색인팀', 't', 't') ON CONFLICT DO NOTHING");
        p = project(em, "가상 색인 사업", "GOV", "NORMAL", "D761");
        pm = activeUser(em, "ixpm", "D761");
        member(em, p, pm, "PM");
        dir = Files.createDirectories(nasRoot.resolve("p-" + UUID.randomUUID()));
        folder = folder(p, "증적자료", dir);
        loginAs(pm);
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private ProjectFolder folder(Project project, String label, Path path) {
        ProjectFolder f = new ProjectFolder();
        f.setProject(project);
        f.setLabel(label);
        f.setNasPath(path.toString());
        em.persist(f);
        em.flush();
        return f;
    }

    private Path write(String rel, String text) throws IOException {
        Path f = dir.resolve(rel);
        Files.createDirectories(f.getParent());
        Files.writeString(f, text, StandardCharsets.UTF_8);
        return f;
    }

    private Map<String, Object> row(Path f) {
        return jdbc.queryForMap("SELECT * FROM doc_index_file WHERE project_id = ? AND nas_path = ?",
            p.getProjectId(), f.normalize().toString());
    }

    private long fileCount() {
        return jdbc.queryForObject("SELECT count(*) FROM doc_index_file WHERE project_id = ?", Long.class, p.getProjectId());
    }

    private List<String> search(String tsquery) {
        return jdbc.queryForList("SELECT content FROM doc_index_chunk WHERE project_id = ? AND tokens @@ ?::tsquery ORDER BY chunk_id",
            String.class, p.getProjectId(), tsquery);
    }

    private void index() {
        service.scanProject(p.getProjectId());
        service.processQueue();
    }

    @Test
    @DisplayName("하위 폴더까지 훑어 색인하고, 2글자 토큰으로 찾을 수 있다. 숨김·임시 파일은 뺀다")
    void indexesRecursively() throws IOException {
        Path a = write("가상 검수 메모.txt", "가상 장비의 검수조서는 2026-04-28에 작성했다.");
        Path b = write("1차년도/정산/가상 회의 기록.txt", "중간보고 일정 협의. 납품일이 5월로 밀렸다.");
        write(".숨김.txt", "보이지 않아야 한다");
        write("~$임시.txt", "보이지 않아야 한다");
        write(".git/설정.txt", "보이지 않아야 한다");

        index();

        assertThat(fileCount()).isEqualTo(2);
        assertThat(row(a)).containsEntry("status", "INDEXED").containsEntry("chunk_count", 1)
            .containsEntry("indexer_version", DocIndexService.INDEXER_VERSION);
        assertThat(row(a).get("sha256").toString()).hasSize(64);
        assertThat(row(b)).containsEntry("status", "INDEXED").containsEntry("folder_id", folder.getFolderId());
        // 조사가 붙은 단어(납품일이)도 2글자 토큰으로 찾힌다
        assertThat(search("'납품' & '품일'")).singleElement().asString().contains("납품일이 5월로");
        assertThat(search("'검수' & '조서'")).singleElement().asString().contains("검수조서");
        assertThat(search("'보이'")).isEmpty();
    }

    @Test
    @DisplayName("다시 훑으면 바뀐 파일만 대기, 사라진 파일은 지운다. 수정 시각만 바뀌고 내용이 같으면 문단을 다시 만들지 않는다")
    void incremental() throws IOException {
        Path a = write("가상 A.txt", "첫 내용 가상 검수");
        Path b = write("가상 B.txt", "그대로 두는 가상 문서");
        Path c = write("가상 C.txt", "곧 지울 가상 문서");
        index();
        long bChunk = jdbc.queryForObject("SELECT chunk_id FROM doc_index_chunk WHERE file_id = ?", Long.class, row(b).get("file_id"));

        var unchanged = service.scanProject(p.getProjectId());
        assertThat(unchanged.pending()).isZero();
        assertThat(unchanged.added()).isZero();

        Files.writeString(a, "바뀐 내용 가상 정산 보고", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(a, FileTime.from(Instant.now().plusSeconds(60)));
        Files.setLastModifiedTime(b, FileTime.from(Instant.now().plusSeconds(120)));   // 내용은 그대로
        Files.delete(c);

        var r = service.scanProject(p.getProjectId());
        assertThat(r.pending()).isEqualTo(2);
        assertThat(r.removed()).isEqualTo(1);
        assertThat(row(a)).containsEntry("status", "PENDING");
        service.processQueue();

        assertThat(search("'정산'")).singleElement().asString().contains("바뀐 내용");
        assertThat(search("'검수'")).isEmpty();
        assertThat(row(b)).containsEntry("status", "INDEXED");
        assertThat(jdbc.queryForObject("SELECT chunk_id FROM doc_index_chunk WHERE file_id = ?", Long.class, row(b).get("file_id")))
            .isEqualTo(bChunk);
        assertThat(fileCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("색인기 버전이 낮은 파일은 다음 훑기에서 다시 색인한다")
    void versionBump() throws IOException {
        Path a = write("가상 A.txt", "가상 검수 문서");
        index();
        jdbc.update("UPDATE doc_index_file SET indexer_version = 0 WHERE project_id = ?", p.getProjectId());

        assertThat(service.scanProject(p.getProjectId()).pending()).isEqualTo(1);
        service.processQueue();
        assertThat(row(a)).containsEntry("status", "INDEXED").containsEntry("indexer_version", DocIndexService.INDEXER_VERSION);
    }

    @Test
    @DisplayName("지원 안 하는 형식·크기 상한·본문 없음·개수 상한은 SKIPPED와 이유. 깨진 파일은 FAILED")
    void skipsAndFailures() throws IOException {
        Path jpg = write("사진.jpg", "not really an image");
        Path big = dir.resolve("큰 파일.txt");
        Files.write(big, new byte[1024 * 1024 + 10]);
        Path empty = write("빈 문서.txt", "   ");
        Path broken = write("깨진 파일.pdf", "%PDF-1.7 this is not a real pdf body");
        write("정상.txt", "가상 정상 문서");
        Path over = write("힣 넘치는 파일.txt", "상한을 넘는 여섯째 파일");   // 상한 5개, 경로 순서로 마지막

        index();

        assertThat(fileCount()).isEqualTo(6);
        assertThat(row(jpg)).containsEntry("status", "SKIPPED").containsEntry("skip_reason", "UNSUPPORTED");
        assertThat(row(big)).containsEntry("status", "SKIPPED").containsEntry("skip_reason", "TOO_LARGE");
        assertThat(row(empty)).containsEntry("status", "SKIPPED").containsEntry("skip_reason", "NO_TEXT");
        assertThat(row(broken)).containsEntry("status", "FAILED");
        assertThat(row(broken).get("error").toString()).doesNotContain("real pdf body");
        assertThat(row(over)).containsEntry("status", "SKIPPED").containsEntry("skip_reason", "FILE_LIMIT");

        // 실패 파일은 바뀌기 전에는 다시 집지 않는다 (무한 재시도 없음)
        assertThat(service.scanProject(p.getProjectId()).pending()).isZero();
        assertThat(service.processQueue()).isZero();
    }

    @Test
    @DisplayName("금액 민감: 파일명 단어, 예산 자료 폴더, 집행 항목·집행 증빙 첨부는 파일 전체, 금액 형식은 그 문단만 (Q-5)")
    void amountSensitivity() throws IOException {
        Path byName = write("가상 세금계산서.txt", "공급자 가상상사");
        Path plain = write("가상 회의록.txt", "가상 회의 내용\n\n공급가액 1,000,000원을 확인했다.");
        Path inBudget = write("예산/가상 메모.txt", "예산 폴더 안 메모");
        Path attached = write("가상 첨부.txt", "집행 항목에 붙인 파일");
        Path evidence = write("가상 증빙.txt", "집행 증빙에 붙인 파일");
        Path obligation = write("가상 보고 증빙.txt", "의무 일정 증빙에 붙인 파일");

        ProjectFolder budget = folder(p, "예산 자료", dir.resolve("예산"));
        jdbc.update("UPDATE project_folder SET amount_sensitive = TRUE WHERE folder_id = ?", budget.getFolderId());
        attach("PAYMENT", 9001L, attached);
        long payEvidence = evidenceItem("PAYMENT");
        long oblEvidence = evidenceItem("OBLIGATION");
        attach("EVIDENCE", payEvidence, evidence);
        attach("EVIDENCE", oblEvidence, obligation);

        index();

        assertThat(row(byName)).containsEntry("amount_sensitive", true);
        assertThat(row(inBudget)).containsEntry("amount_sensitive", true);
        assertThat(row(attached)).containsEntry("amount_sensitive", true);
        assertThat(row(evidence)).containsEntry("amount_sensitive", true);
        assertThat(row(obligation)).containsEntry("amount_sensitive", false);
        assertThat(row(plain)).containsEntry("amount_sensitive", false);
        assertThat(jdbc.queryForList("SELECT amount_sensitive FROM doc_index_chunk WHERE file_id = ?", Boolean.class,
            row(plain).get("file_id"))).containsExactly(true);   // 짧은 글이라 문단 하나

        // 첨부를 떼면 다음 훑기에서 민감 표시가 풀린다
        jdbc.update("DELETE FROM document_ref WHERE ref_type = 'PAYMENT' AND ref_entity_id = 9001");
        service.scanProject(p.getProjectId());
        assertThat(row(attached)).containsEntry("amount_sensitive", false);
    }

    @Test
    @DisplayName("기밀로 바꾸면 같은 트랜잭션에서 색인을 지우고, 이후 훑기·계기는 아무것도 만들지 않는다 (Q-4)")
    void secretPurges() throws IOException {
        write("가상 A.txt", "가상 검수 문서");
        index();
        assertThat(fileCount()).isEqualTo(1);

        manage.update(p.getProjectId(), new UpdateProjectRequest(null, null, null, null, null, null, null, "SECRET", null, "가상 기밀 전환"));
        assertThat(fileCount()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM doc_index_chunk WHERE project_id = ?", Long.class, p.getProjectId())).isZero();

        em.flush();
        listener.onSourceChanged(new DocSourceChangedEvent(p.getProjectId()));
        service.scanAll();
        assertThat(fileCount()).isZero();
    }

    @Test
    @DisplayName("대기 중 파일을 처리하기 직전에 기밀이 되면 문단을 넣지 않는다")
    void secretBeforeWrite() throws IOException {
        write("가상 A.txt", "가상 검수 문서");
        service.scanProject(p.getProjectId());
        jdbc.update("UPDATE project SET security_level = 'SECRET' WHERE project_id = ?", p.getProjectId());

        service.processQueue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM doc_index_chunk WHERE project_id = ?", Long.class, p.getProjectId())).isZero();
    }

    @Test
    @DisplayName("폴더 등록을 지우면 그 폴더의 색인도 지워진다. 보관 사업은 훑지 않는다")
    void folderDeleteAndArchived() throws IOException {
        write("가상 A.txt", "가상 검수 문서");
        index();
        jdbc.update("DELETE FROM project_folder WHERE folder_id = ?", folder.getFolderId());
        assertThat(fileCount()).isZero();

        ProjectFolder again = folder(p, "다시", dir);
        jdbc.update("UPDATE project SET archived_at = now() WHERE project_id = ?", p.getProjectId());
        assertThat(service.scanProject(p.getProjectId()).found()).isZero();
        assertThat(again.getFolderId()).isNotNull();
    }

    @Test
    @DisplayName("계기(폴더·저장·첨부)는 색인이 켜져 있으면 그 사업을 바로 훑고 색인한다")
    void trigger() throws IOException {
        write("가상 A.txt", "가상 검수 문서");
        listener.onSourceChanged(new DocSourceChangedEvent(p.getProjectId()));
        assertThat(search("'검수'")).hasSize(1);
    }

    private void attach(String refType, long refId, Path file) {
        Long docId = jdbc.queryForObject("""
            INSERT INTO document_link (title, original_url, project_id, source, created_by, updated_by)
            VALUES ('가상 첨부', ?, ?, 'NAS', 't', 't') RETURNING document_id""",
            Long.class, file.normalize().toString(), p.getProjectId());
        jdbc.update("INSERT INTO document_ref (document_id, ref_type, ref_entity_id, created_by, updated_by) VALUES (?, ?, ?, 't', 't')",
            docId, refType, refId);
    }

    private long evidenceItem(String targetType) {
        Long typeId = jdbc.queryForObject("SELECT evidence_type_id FROM evidence_type WHERE code = 'TAX_INVOICE'", Long.class);
        return jdbc.queryForObject("""
            INSERT INTO evidence_item (project_id, target_type, target_id, evidence_type_id, created_by, updated_by)
            VALUES (?, ?, 9100, ?, 't', 't') RETURNING evidence_item_id""",
            Long.class, p.getProjectId(), targetType, typeId);
    }
}
