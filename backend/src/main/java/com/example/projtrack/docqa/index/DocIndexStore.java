package com.example.projtrack.docqa.index;

import com.example.projtrack.docqa.text.KoreanBigramTokenizer;
import com.example.projtrack.docqa.text.TextChunk;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 색인 테이블 접근 (V23). tsvector 리터럴 캐스팅·{@code FOR UPDATE SKIP LOCKED}·일괄 넣기가 필요해 JdbcTemplate로 쓴다.
 * 색인 행은 시스템이 만들므로 작성자는 {@code system}이다.
 */
@Repository
public class DocIndexStore {

    static final String SYSTEM = "system";

    private final JdbcTemplate jdbc;

    public DocIndexStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---------------------------------------------------------------- 사업·폴더

    public record ProjectState(String securityLevel, boolean archived) {
        public boolean secret() {
            return "SECRET".equals(securityLevel);
        }
    }

    public Optional<ProjectState> projectState(long projectId) {
        return jdbc.query("SELECT security_level, archived_at IS NOT NULL AS archived FROM project WHERE project_id = ?",
            (rs, i) -> new ProjectState(rs.getString(1), rs.getBoolean(2)), projectId).stream().findFirst();
    }

    /** 색인 대상 사업: 폴더가 있고 기밀이 아니며 보관되지 않은 사업 */
    public List<Long> indexableProjectIds() {
        return jdbc.queryForList("""
            SELECT DISTINCT p.project_id FROM project p JOIN project_folder f ON f.project_id = p.project_id
            WHERE p.security_level <> 'SECRET' AND p.archived_at IS NULL ORDER BY p.project_id""", Long.class);
    }

    public record Folder(long folderId, String nasPath, boolean amountSensitive) {}

    public List<Folder> folders(long projectId) {
        return jdbc.query("SELECT folder_id, nas_path, amount_sensitive FROM project_folder WHERE project_id = ? ORDER BY sort_order, folder_id",
            (rs, i) -> new Folder(rs.getLong(1), rs.getString(2), rs.getBoolean(3)), projectId);
    }

    /** 집행 항목이나 집행 항목의 증빙에 첨부된 NAS 경로 (Q-5 1) */
    public Set<String> paymentAttachmentPaths(long projectId) {
        return new HashSet<>(jdbc.queryForList("""
            SELECT DISTINCT d.original_url FROM document_link d
            JOIN document_ref r ON r.document_id = d.document_id
            LEFT JOIN evidence_item e ON r.ref_type = 'EVIDENCE' AND e.evidence_item_id = r.ref_entity_id
            WHERE d.project_id = ? AND d.source = 'NAS'
              AND (r.ref_type = 'PAYMENT' OR (r.ref_type = 'EVIDENCE' AND e.target_type = 'PAYMENT'))""",
            String.class, projectId));
    }

    // ---------------------------------------------------------------- 파일 행

    public record FileRow(long fileId, Long folderId, String nasPath, long sizeBytes, OffsetDateTime modifiedAt,
                          String status, String skipReason, String sha256, int indexerVersion, int chunkCount,
                          boolean amountSensitive) {}

    private static final String FILE_COLS =
        "file_id, folder_id, nas_path, size_bytes, modified_at, status, skip_reason, sha256, indexer_version, chunk_count, amount_sensitive";

    private static FileRow mapFile(java.sql.ResultSet rs) throws java.sql.SQLException {
        long folder = rs.getLong(2);
        return new FileRow(rs.getLong(1), rs.wasNull() ? null : folder, rs.getString(3), rs.getLong(4),
            rs.getObject(5, OffsetDateTime.class), rs.getString(6), rs.getString(7), rs.getString(8), rs.getInt(9),
            rs.getInt(10), rs.getBoolean(11));
    }

    public List<FileRow> files(long projectId) {
        return jdbc.query("SELECT " + FILE_COLS + " FROM doc_index_file WHERE project_id = ?",
            (rs, i) -> mapFile(rs), projectId);
    }

    public Optional<FileRow> file(long fileId) {
        return jdbc.query("SELECT " + FILE_COLS + " FROM doc_index_file WHERE file_id = ?",
            (rs, i) -> mapFile(rs), fileId).stream().findFirst();
    }

    public Optional<FileRow> fileByPath(long projectId, String nasPath) {
        return jdbc.query("SELECT " + FILE_COLS + " FROM doc_index_file WHERE project_id = ? AND nas_path = ?",
            (rs, i) -> mapFile(rs), projectId, nasPath).stream().findFirst();
    }

    public long projectIdOf(long fileId) {
        return jdbc.queryForObject("SELECT project_id FROM doc_index_file WHERE file_id = ?", Long.class, fileId);
    }

    /** 새 파일 행. {@code status}가 SKIPPED면 이유를 함께 */
    public void insertFile(long projectId, long folderId, String nasPath, String fileName, long size,
                           OffsetDateTime modified, String status, String skipReason, boolean amountSensitive) {
        jdbc.update("""
            INSERT INTO doc_index_file (project_id, folder_id, nas_path, file_name, size_bytes, modified_at, status,
                skip_reason, amount_sensitive, created_by, updated_by)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (project_id, nas_path) DO NOTHING""",
            projectId, folderId, nasPath, truncate(fileName, 300), size, ts(modified), status, skipReason,
            amountSensitive, SYSTEM, SYSTEM);
    }

    /** 파일이 바뀌었거나 색인기 버전이 올랐다 → 다시 대기. 크기·수정 시각·폴더를 새 값으로 */
    public void markPending(long fileId, long folderId, long size, OffsetDateTime modified) {
        jdbc.update("""
            UPDATE doc_index_file SET folder_id = ?, size_bytes = ?, modified_at = ?, status = 'PENDING',
                skip_reason = NULL, error = NULL, claimed_at = NULL, updated_by = ?, updated_at = now()
            WHERE file_id = ?""", folderId, size, ts(modified), SYSTEM, fileId);
    }

    /** 색인하지 않는 파일 (크기·형식·개수 상한). 문단은 지운다 */
    public void markSkipped(long fileId, long folderId, long size, OffsetDateTime modified, String reason) {
        jdbc.update("DELETE FROM doc_index_chunk WHERE file_id = ?", fileId);
        jdbc.update("""
            UPDATE doc_index_file SET folder_id = ?, size_bytes = ?, modified_at = ?, status = 'SKIPPED',
                skip_reason = ?, error = NULL, chunk_count = 0, claimed_at = NULL, updated_by = ?, updated_at = now()
            WHERE file_id = ?""", folderId, size, ts(modified), reason, SYSTEM, fileId);
    }

    public void updateFolder(long fileId, long folderId) {
        jdbc.update("UPDATE doc_index_file SET folder_id = ?, updated_by = ?, updated_at = now() WHERE file_id = ? AND folder_id IS DISTINCT FROM ?",
            folderId, SYSTEM, fileId, folderId);
    }

    public void setFileSensitive(long fileId, boolean sensitive) {
        jdbc.update("UPDATE doc_index_file SET amount_sensitive = ?, updated_by = ?, updated_at = now() WHERE file_id = ? AND amount_sensitive <> ?",
            sensitive, SYSTEM, fileId, sensitive);
    }

    public int deleteFiles(Collection<Long> fileIds) {
        int n = 0;
        for (Long id : fileIds) n += jdbc.update("DELETE FROM doc_index_file WHERE file_id = ?", id);
        return n;
    }

    public int deleteFolderFiles(long folderId) {
        return jdbc.update("DELETE FROM doc_index_file WHERE folder_id = ?", folderId);
    }

    /** 사업 색인 전체 삭제 (기밀 전환, Q-4). 문단은 FK로 함께 지워진다 */
    public int purgeProject(long projectId) {
        // 사업 행을 먼저 잠가, 지금 문단을 넣고 있는 작업자(lockForWrite)가 끝난 뒤 지운다
        jdbc.queryForList("SELECT project_id FROM project WHERE project_id = ? FOR UPDATE", Long.class, projectId);
        jdbc.update("DELETE FROM doc_index_chunk WHERE project_id = ?", projectId);
        return jdbc.update("DELETE FROM doc_index_file WHERE project_id = ?", projectId);
    }

    // ---------------------------------------------------------------- 대기열 (R-3)

    /** 대기 파일을 n개 집는다. 다른 작업자가 잡은 행은 건너뛰고, 오래전에 집힌 행은 다시 집는다 */
    public List<Long> claim(int n, Duration claimTimeout) {
        return jdbc.queryForList("""
            UPDATE doc_index_file SET claimed_at = now()
            WHERE file_id IN (
                SELECT file_id FROM doc_index_file
                WHERE status = 'PENDING' AND (claimed_at IS NULL OR claimed_at < now() - make_interval(secs => ?))
                ORDER BY file_id LIMIT ? FOR UPDATE SKIP LOCKED)
            RETURNING file_id""", Long.class, (double) claimTimeout.toSeconds(), n);
    }

    public void saveChunks(long fileId, long projectId, List<TextChunk> chunks, List<Boolean> sensitive) {
        jdbc.update("DELETE FROM doc_index_chunk WHERE file_id = ?", fileId);
        List<Object[]> rows = new java.util.ArrayList<>(chunks.size());
        for (int i = 0; i < chunks.size(); i++) {
            TextChunk c = chunks.get(i);
            String tokens = KoreanBigramTokenizer.toTsvector(KoreanBigramTokenizer.tokenize(c.content()));
            rows.add(new Object[] {fileId, projectId, c.seq(), truncate(c.locator(), 100), c.content(), tokens,
                sensitive.get(i), SYSTEM});
        }
        jdbc.batchUpdate("""
            INSERT INTO doc_index_chunk (file_id, project_id, seq, locator, content, tokens, amount_sensitive, created_by)
            VALUES (?, ?, ?, ?, ?, ?::tsvector, ?, ?)""", rows);
    }

    /** 내용(SHA-256)과 색인기 버전이 그대로면 문단을 다시 만들지 않는다 (수정 시각만 바뀐 경우) */
    public void markIndexedUnchanged(long fileId) {
        jdbc.update("""
            UPDATE doc_index_file SET status = 'INDEXED', claimed_at = NULL, updated_by = ?, updated_at = now()
            WHERE file_id = ?""", SYSTEM, fileId);
    }

    /**
     * 문단을 넣기 전에 잠근다: 사업 행은 공유 잠금(기밀 전환과 겹치지 않게), 파일 행은 배타 잠금.
     * 사업이 기밀이거나 파일 행이 없어졌으면 false
     */
    public boolean lockForWrite(long projectId, long fileId) {
        List<String> level = jdbc.queryForList(
            "SELECT security_level FROM project WHERE project_id = ? FOR SHARE", String.class, projectId);
        if (level.isEmpty() || "SECRET".equals(level.getFirst())) return false;
        return !jdbc.queryForList("SELECT file_id FROM doc_index_file WHERE file_id = ? FOR UPDATE", Long.class, fileId).isEmpty();
    }

    public void markIndexed(long fileId, String sha256, int chunkCount, int version, String note) {
        jdbc.update("""
            UPDATE doc_index_file SET status = 'INDEXED', sha256 = ?, chunk_count = ?, indexer_version = ?,
                skip_reason = NULL, error = ?, indexed_at = now(), claimed_at = NULL, updated_by = ?, updated_at = now()
            WHERE file_id = ?""", sha256, chunkCount, version, truncate(note, 500), SYSTEM, fileId);
    }

    /** 본문 없음(스캔)·지원 안 함 등 추출 단계에서 건너뜀 */
    public void markSkippedAfterRead(long fileId, String sha256, String reason, int version) {
        jdbc.update("DELETE FROM doc_index_chunk WHERE file_id = ?", fileId);
        jdbc.update("""
            UPDATE doc_index_file SET status = 'SKIPPED', sha256 = ?, skip_reason = ?, error = NULL, chunk_count = 0,
                indexer_version = ?, indexed_at = now(), claimed_at = NULL, updated_by = ?, updated_at = now()
            WHERE file_id = ?""", sha256, reason, version, SYSTEM, fileId);
    }

    public void markFailed(long fileId, String error, int version) {
        jdbc.update("DELETE FROM doc_index_chunk WHERE file_id = ?", fileId);
        jdbc.update("""
            UPDATE doc_index_file SET status = 'FAILED', error = ?, chunk_count = 0, indexer_version = ?,
                claimed_at = NULL, updated_by = ?, updated_at = now()
            WHERE file_id = ?""", truncate(error, 500), version, SYSTEM, fileId);
    }

    /** 파일이 사라졌다 */
    public void deleteFile(long fileId) {
        jdbc.update("DELETE FROM doc_index_file WHERE file_id = ?", fileId);
    }

    // ---------------------------------------------------------------- 검색·현황 (Q-a2)

    /** 검색 후보 문단. {@code nasPath}는 원본 열기 키를 만들 때 쓴다 */
    public record Hit(long chunkId, long fileId, String fileName, String nasPath, String locator, String content, double rank) {}

    /**
     * 토큰 중 하나라도 맞는 문단을 순위 순으로 (slice-evidence-qa.md §B). 사업 조건과 금액 민감 거르기를 SQL에서 한다
     * (조회 뒤 거르기 아님, §D). {@code tsquery}는 {@link #orQuery} 리터럴
     */
    public List<Hit> search(long projectId, String tsquery, boolean includeSensitive, int limit) {
        return jdbc.query("""
            SELECT c.chunk_id, c.file_id, f.file_name, f.nas_path, c.locator, c.content,
                   ts_rank_cd(c.tokens, q.q) AS rank
            FROM doc_index_chunk c
            JOIN doc_index_file f ON f.file_id = c.file_id
            CROSS JOIN (SELECT ?::tsquery AS q) q
            WHERE c.project_id = ? AND f.project_id = c.project_id AND f.status = 'INDEXED'
              AND c.tokens @@ q.q
              AND (? OR NOT (c.amount_sensitive OR f.amount_sensitive))
            ORDER BY rank DESC, c.chunk_id
            LIMIT ?""",
            (rs, i) -> new Hit(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getString(6), rs.getDouble(7)),
            tsquery, projectId, includeSensitive, limit);
    }

    /** 금액 권한이 없어 뺀 문단 수 (Q-5 안내) */
    public int countSensitiveHits(long projectId, String tsquery) {
        Integer n = jdbc.queryForObject("""
            SELECT count(*) FROM doc_index_chunk c JOIN doc_index_file f ON f.file_id = c.file_id
            WHERE c.project_id = ? AND f.status = 'INDEXED' AND c.tokens @@ ?::tsquery
              AND (c.amount_sensitive OR f.amount_sensitive)""", Integer.class, projectId, tsquery);
        return n == null ? 0 : n;
    }

    /** 토큰 OR 검색식 리터럴 ({@code 'a' | 'b'}). 토큰은 한글·영문 소문자·숫자만이라 이스케이프가 필요 없다 */
    public static String orQuery(List<String> tokens) {
        return String.join(" | ", tokens.stream().map(t -> "'" + t + "'").toList());
    }

    public record Counts(int indexed, int pending, int failed, int skipped, OffsetDateTime lastIndexedAt) {}

    public Counts counts(long projectId) {
        return jdbc.queryForObject("""
            SELECT count(*) FILTER (WHERE status = 'INDEXED'), count(*) FILTER (WHERE status = 'PENDING'),
                   count(*) FILTER (WHERE status = 'FAILED'), count(*) FILTER (WHERE status = 'SKIPPED'),
                   max(indexed_at)
            FROM doc_index_file WHERE project_id = ?""",
            (rs, i) -> new Counts(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4),
                rs.getObject(5, OffsetDateTime.class)), projectId);
    }

    public int folderCount(long projectId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM project_folder WHERE project_id = ?", Integer.class, projectId);
        return n == null ? 0 : n;
    }

    public record ProblemFile(long fileId, String fileName, String nasPath, String status, String skipReason,
                              String error, long sizeBytes, OffsetDateTime modifiedAt) {}

    /** 색인되지 않은 파일 (FAILED·SKIPPED) */
    public List<ProblemFile> problemFiles(long projectId, String status) {
        return jdbc.query("""
            SELECT file_id, file_name, nas_path, status, skip_reason, error, size_bytes, modified_at
            FROM doc_index_file WHERE project_id = ? AND status = ? ORDER BY nas_path LIMIT 1000""",
            (rs, i) -> new ProblemFile(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getString(5), rs.getString(6), rs.getLong(7), rs.getObject(8, OffsetDateTime.class)),
            projectId, status);
    }

    /** 다시 색인: 색인기 버전을 0으로 낮춰 다음 훑기에서 모든 파일을 다시 추출하게 한다 */
    public int resetVersion(long projectId) {
        return jdbc.update("UPDATE doc_index_file SET indexer_version = 0, sha256 = NULL, updated_by = ?, updated_at = now() WHERE project_id = ?",
            SYSTEM, projectId);
    }

    public record ProjectCounts(long projectId, int indexed, int pending, int failed, int skipped, long chunks) {}

    /** 관리자 현황: 사업 ID별 건수만 (사업 내용·파일명 없음) */
    public List<ProjectCounts> countsByProject() {
        return jdbc.query("""
            SELECT f.project_id,
                   count(*) FILTER (WHERE f.status = 'INDEXED'), count(*) FILTER (WHERE f.status = 'PENDING'),
                   count(*) FILTER (WHERE f.status = 'FAILED'), count(*) FILTER (WHERE f.status = 'SKIPPED'),
                   coalesce(sum(f.chunk_count), 0)
            FROM doc_index_file f GROUP BY f.project_id ORDER BY f.project_id""",
            (rs, i) -> new ProjectCounts(rs.getLong(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5), rs.getLong(6)));
    }

    private static Timestamp ts(OffsetDateTime t) {
        return Timestamp.from(t.withOffsetSameInstant(ZoneOffset.UTC).toInstant());
    }

    static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
