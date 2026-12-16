package com.example.projtrack.docqa.index;

import com.example.projtrack.docqa.DocQaProperties;
import com.example.projtrack.docqa.extract.TextExtraction;
import com.example.projtrack.docqa.text.AmountSensitivity;
import com.example.projtrack.docqa.text.TextChunk;
import com.example.projtrack.docqa.text.TextChunker;
import com.example.projtrack.nas.NasProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 증적 본문 색인 (slice-evidence-qa.md §A, 결정 R-2·R-3). 지우고 다시 만들 수 있는 파생 데이터만 다룬다.
 *
 * <ul>
 *   <li><b>훑기</b>({@link #scanProject}): 사업 폴더를 하위까지(깊이·개수 상한) 돌며 파일 행을 맞춘다.
 *       새 파일·바뀐 파일(크기·수정 시각)·색인기 버전이 낮은 파일은 대기(PENDING), 사라진 파일은 지운다</li>
 *   <li><b>색인</b>({@link #processQueue}): 대기 파일을 집어 본문 추출 → 문단 → 토큰 → 저장.
 *       내용(SHA-256)이 같으면 추출하지 않는다</li>
 *   <li>기밀 사업은 훑지도 색인하지도 않는다. 기밀 전환 시 {@link #purgeProject}로 바로 지운다 (Q-4)</li>
 * </ul>
 * 사용자 요청 처리 중에는 부르지 않는다. 권한 검사가 없는 내부 서비스이고, API는 Q-a2에서 따로 둔다.
 */
@Slf4j
@Service
public class DocIndexService {

    /** 토큰·문단·추출 규칙을 바꾸면 올린다 → 다음 훑기에서 모든 파일을 다시 색인 */
    public static final int INDEXER_VERSION = 1;

    public static final String SKIP_TOO_LARGE = "TOO_LARGE";
    public static final String SKIP_UNSUPPORTED = "UNSUPPORTED";
    public static final String SKIP_NO_TEXT = "NO_TEXT";
    public static final String SKIP_FILE_LIMIT = "FILE_LIMIT";
    private static final Set<String> SCAN_SKIPS = Set.of(SKIP_TOO_LARGE, SKIP_UNSUPPORTED, SKIP_FILE_LIMIT);

    /** 한 번 대기열을 돌 때 처리하는 최대 파일 수 (다음 주기에 이어서) */
    static final int MAX_FILES_PER_RUN = 500;

    private final DocIndexStore store;
    private final TextExtraction extraction;
    private final DocQaProperties props;
    private final NasProperties nasProps;
    private final TransactionTemplate tx;
    private final TaskExecutor executor;

    public DocIndexService(DocIndexStore store, TextExtraction extraction, DocQaProperties props,
                           NasProperties nasProps, TransactionTemplate tx,
                           @Qualifier("docqaExecutor") TaskExecutor executor) {
        this.store = store;
        this.extraction = extraction;
        this.props = props;
        this.nasProps = nasProps;
        this.tx = tx;
        this.executor = executor;
    }

    public record ScanResult(int found, int added, int pending, int skipped, int removed) {}

    // =====================================================================
    // 훑기
    // =====================================================================

    /** 색인 대상 사업 전체를 훑는다 (새벽 배치) */
    public void scanAll() {
        List<Long> ids = store.indexableProjectIds();
        int added = 0, pending = 0, removed = 0;
        for (Long id : ids) {
            try {
                ScanResult r = scanProject(id);
                added += r.added();
                pending += r.pending();
                removed += r.removed();
            } catch (RuntimeException e) {
                log.warn("문서 색인 훑기 실패: 사업 {} ({})", id, summarize(e));
            }
        }
        log.info("문서 색인 훑기: 사업 {}건, 새 파일 {}, 다시 색인 {}, 삭제 {}", ids.size(), added, pending, removed);
    }

    public ScanResult scanProject(long projectId) {
        var state = store.projectState(projectId).orElse(null);
        if (state == null) return new ScanResult(0, 0, 0, 0, 0);
        if (state.secret()) {
            tx.executeWithoutResult(s -> store.purgeProject(projectId));
            return new ScanResult(0, 0, 0, 0, 0);
        }
        if (state.archived()) return new ScanResult(0, 0, 0, 0, 0);

        List<DocIndexStore.Folder> folders = store.folders(projectId);
        Map<String, Found> found = collect(folders);
        Set<String> attached = store.paymentAttachmentPaths(projectId).stream()
            .map(DocIndexService::normalize).collect(Collectors.toSet());
        List<Path> flaggedFolders = folders.stream().filter(DocIndexStore.Folder::amountSensitive)
            .map(f -> Path.of(f.nasPath()).normalize()).toList();
        Map<String, DocIndexStore.FileRow> existing = store.files(projectId).stream()
            .collect(Collectors.toMap(DocIndexStore.FileRow::nasPath, Function.identity(), (a, b) -> a));

        int added = 0, pending = 0, skipped = 0, i = 0;
        int maxFiles = props.index().maxFilesPerProject();
        // 상한은 경로 순서로 적용한다 — 폴더 탐색 순서가 달라도 같은 파일이 상한 밖에 남는다
        for (Found f : found.values().stream().sorted(java.util.Comparator.comparing(Found::path)).toList()) {
            String skip = i++ >= maxFiles ? SKIP_FILE_LIMIT
                : !extraction.supports(f.name()) ? SKIP_UNSUPPORTED
                : f.size() > props.maxFileBytes() ? SKIP_TOO_LARGE
                : null;
            boolean sensitive = attached.contains(f.path())
                || flaggedFolders.stream().anyMatch(dir -> Path.of(f.path()).startsWith(dir))
                || AmountSensitivity.fileNameSensitive(f.name(), props.amountKeywords());

            DocIndexStore.FileRow row = existing.remove(f.path());
            if (row == null) {
                store.insertFile(projectId, f.folderId(), f.path(), f.name(), f.size(), f.modified(),
                    skip == null ? "PENDING" : "SKIPPED", skip, sensitive);
                added++;
                if (skip != null) skipped++;
                continue;
            }
            store.updateFolder(row.fileId(), f.folderId());
            store.setFileSensitive(row.fileId(), sensitive);
            boolean changed = row.sizeBytes() != f.size() || !sameMillis(row.modifiedAt(), f.modified());
            if (skip != null) {
                if (!"SKIPPED".equals(row.status()) || !skip.equals(row.skipReason()) || changed) {
                    store.markSkipped(row.fileId(), f.folderId(), f.size(), f.modified(), skip);
                    skipped++;
                }
            } else if (changed || row.indexerVersion() < INDEXER_VERSION
                || ("SKIPPED".equals(row.status()) && SCAN_SKIPS.contains(row.skipReason()))) {
                if (!"PENDING".equals(row.status()) || changed) {
                    store.markPending(row.fileId(), f.folderId(), f.size(), f.modified());
                    pending++;
                }
            }
        }
        int removed = existing.isEmpty() ? 0
            : store.deleteFiles(existing.values().stream().map(DocIndexStore.FileRow::fileId).toList());
        return new ScanResult(found.size(), added, pending, skipped, removed);
    }

    /** 사업 하나의 미리보기 집계 */
    public record ProjectEstimate(long projectId, int files, int supported, int unsupported, int tooLarge,
                                  int overLimit, long supportedBytes) {}

    /** 전체 미리보기 (slice-evidence-qa.md §H). 형식별 건수는 확장자(소문자)별 파일 수 */
    public record Estimate(List<ProjectEstimate> projects, Map<String, Integer> byExtension, long totalBytes,
                           long supportedBytes) {}

    /**
     * 첫 색인 전 미리보기: 색인 대상 사업의 폴더를 훑어 파일 수·형식·크기만 센다.
     * 본문을 읽지 않고, 색인 테이블에 쓰지 않으며, 파일명을 내보내지 않는다. 색인이 꺼져 있어도 된다.
     */
    public Estimate estimate() {
        List<ProjectEstimate> projects = new ArrayList<>();
        Map<String, Integer> byExt = new java.util.TreeMap<>();
        long total = 0, supportedTotal = 0;
        for (Long id : store.indexableProjectIds()) {
            Map<String, Found> found = collect(store.folders(id));
            int i = 0, supported = 0, unsupported = 0, tooLarge = 0, over = 0;
            long bytes = 0;
            for (Found f : found.values().stream().sorted(java.util.Comparator.comparing(Found::path)).toList()) {
                byExt.merge(TextExtraction.extension(f.name()).isEmpty() ? "(없음)" : TextExtraction.extension(f.name()), 1, Integer::sum);
                total += f.size();
                if (i++ >= props.index().maxFilesPerProject()) over++;
                else if (!extraction.supports(f.name())) unsupported++;
                else if (f.size() > props.maxFileBytes()) tooLarge++;
                else {
                    supported++;
                    bytes += f.size();
                }
            }
            supportedTotal += bytes;
            projects.add(new ProjectEstimate(id, found.size(), supported, unsupported, tooLarge, over, bytes));
        }
        log.info("문서 색인 미리보기: 사업 {}건, 파일 {}건", projects.size(),
            projects.stream().mapToInt(ProjectEstimate::files).sum());
        return new Estimate(projects, byExt, total, supportedTotal);
    }

    private record Found(long folderId, String path, String name, long size, OffsetDateTime modified) {}

    /** 폴더를 하위까지 돈다. 링크는 따라가지 않고, 숨김·임시 파일(`.`·`~$`로 시작)은 조용히 뺀다 */
    private Map<String, Found> collect(List<DocIndexStore.Folder> folders) {
        Map<String, Found> found = new LinkedHashMap<>();
        // 상한을 넘는 파일도 FILE_LIMIT으로 남기되, 끝없이 돌지 않게 두 배에서 멈춘다
        int hardCap = props.index().maxFilesPerProject() * 2;
        for (DocIndexStore.Folder folder : folders) {
            Path dir = Path.of(folder.nasPath()).normalize();
            if (!allowed(dir)) {
                log.warn("문서 색인: 허용 루트 밖 폴더 건너뜀 (폴더 {})", folder.folderId());
                continue;
            }
            if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) continue;
            try {
                Files.walkFileTree(dir, EnumSet.noneOf(java.nio.file.FileVisitOption.class), props.index().maxDepth(),
                    new SimpleFileVisitor<>() {
                        @Override
                        public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes attrs) {
                            return !d.equals(dir) && hidden(d) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                            if (!attrs.isRegularFile() || hidden(file)) return FileVisitResult.CONTINUE;
                            String p = file.normalize().toString();
                            found.putIfAbsent(p, new Found(folder.folderId(), p, file.getFileName().toString(),
                                attrs.size(), attrs.lastModifiedTime().toInstant().atOffset(ZoneOffset.UTC)
                                    .truncatedTo(ChronoUnit.MILLIS)));
                            return found.size() >= hardCap ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFileFailed(Path file, IOException e) {
                            return FileVisitResult.CONTINUE;   // 권한 없는 하위 폴더 등은 건너뛴다
                        }
                    });
            } catch (IOException e) {
                log.warn("문서 색인: 폴더를 읽지 못함 (폴더 {}, {})", folder.folderId(), summarize(e));
            }
            if (found.size() >= hardCap) {
                log.warn("문서 색인: 파일 수 상한 초과로 훑기 중단 ({}건)", found.size());
                break;
            }
        }
        return found;
    }

    private boolean allowed(Path dir) {
        return nasProps.allowedRoots().stream().anyMatch(root -> dir.startsWith(Path.of(root).normalize()));
    }

    private static boolean hidden(Path p) {
        String name = p.getFileName() == null ? "" : p.getFileName().toString();
        return name.startsWith(".") || name.startsWith("~$");
    }

    private static boolean sameMillis(OffsetDateTime a, OffsetDateTime b) {
        return a != null && b != null && a.toInstant().toEpochMilli() == b.toInstant().toEpochMilli();
    }

    static String normalize(String path) {
        try {
            return Path.of(path).normalize().toString();
        } catch (RuntimeException e) {
            return path;
        }
    }

    // =====================================================================
    // 색인 (대기열)
    // =====================================================================

    /** 대기 파일을 작업자 수만큼씩 집어 색인 작업 스레드에서 나눠 처리한다 (스케줄러용). 처리한 파일 수 */
    public int processQueue() {
        return processQueue(true);
    }

    /**
     * @param parallel false면 지금 스레드에서 차례로 (색인 작업 스레드 안에서 부를 때 — 같은 풀에 맡기고 기다리면 막힐 수 있다)
     */
    int processQueue(boolean parallel) {
        int workers = parallel ? Math.max(1, props.index().workers()) : 1;
        int done = 0;
        while (done < MAX_FILES_PER_RUN) {
            List<Long> ids = store.claim(workers, props.index().claimTimeout());
            if (ids.isEmpty()) break;
            if (parallel) {
                List<CompletableFuture<Void>> futures = new ArrayList<>();
                for (Long id : ids) futures.add(CompletableFuture.runAsync(() -> processFile(id), executor));
                CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
            } else {
                ids.forEach(this::processFile);
            }
            done += ids.size();
        }
        if (done > 0) log.info("문서 색인: 파일 {}건 처리", done);
        return done;
    }

    /** 파일 하나 색인. 예외를 밖으로 던지지 않고 행 상태(FAILED 등)로 남긴다 */
    void processFile(long fileId) {
        DocIndexStore.FileRow row = store.file(fileId).orElse(null);
        if (row == null) return;
        long projectId = store.projectIdOf(fileId);
        Path path = Path.of(row.nasPath());
        try {
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                store.deleteFile(fileId);
                return;
            }
            String sha = sha256(path);
            if (sha.equals(row.sha256()) && row.indexerVersion() == INDEXER_VERSION && row.chunkCount() > 0) {
                store.markIndexedUnchanged(fileId);
                return;
            }
            TextExtraction.Result result;
            try {
                result = extraction.extract(path);
            } catch (TextExtraction.NoTextException e) {
                store.markSkippedAfterRead(fileId, sha, SKIP_NO_TEXT, INDEXER_VERSION);
                return;
            }
            List<TextChunk> chunks = TextChunker.chunk(result.sections());
            if (chunks.isEmpty()) {
                store.markSkippedAfterRead(fileId, sha, SKIP_NO_TEXT, INDEXER_VERSION);
                return;
            }
            List<Boolean> sensitive = chunks.stream().map(c -> AmountSensitivity.textHasAmount(c.content())).toList();
            String note = result.truncated()
                ? "본문이 " + props.index().maxChars() + "자를 넘어 앞부분만 색인" : null;
            tx.executeWithoutResult(s -> {
                if (!store.lockForWrite(projectId, fileId)) return;   // 그사이 기밀 전환·파일 삭제
                store.saveChunks(fileId, projectId, chunks, sensitive);
                store.markIndexed(fileId, sha, chunks.size(), INDEXER_VERSION, note);
            });
        } catch (TimeoutException e) {
            log.warn("문서 색인 실패: 파일 {} (시간 초과)", fileId);
            store.markFailed(fileId, "추출 시간 초과", INDEXER_VERSION);
        } catch (Exception e) {
            log.warn("문서 색인 실패: 파일 {} ({})", fileId, summarize(e));
            try {
                store.markFailed(fileId, summarize(e), INDEXER_VERSION);
            } catch (RuntimeException ignored) {
                // 행이 이미 지워졌으면 남길 곳이 없다
            }
        }
    }

    static String sha256(Path path) throws IOException {
        try (InputStream in = Files.newInputStream(path)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            return HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 오류 요약: 종류 + 메시지 앞 200자. 본문은 넣지 않는다 */
    static String summarize(Throwable e) {
        String msg = e.getMessage() == null ? "" : e.getMessage().replaceAll("\\s+", " ");
        if (msg.length() > 200) msg = msg.substring(0, 200);
        return e.getClass().getSimpleName() + (msg.isEmpty() ? "" : ": " + msg);
    }

    // =====================================================================
    // 계기
    // =====================================================================

    /** 기밀 전환: 사업 색인을 바로 지운다 (Q-4). 호출한 트랜잭션 안에서, 색인이 꺼져 있어도 */
    public int purgeProject(long projectId) {
        int n = store.purgeProject(projectId);
        if (n > 0) log.info("문서 색인 삭제: 사업 {} 기밀 전환, 파일 {}건", projectId, n);
        return n;
    }

    /** 폴더·파일·첨부가 바뀌었다 → 그 사업을 다시 훑고 대기열을 돈다 (색인 작업 스레드에서) */
    public void requestScan(long projectId) {
        if (!props.enabled()) return;
        executor.execute(() -> {
            try {
                scanProject(projectId);
                processQueue(false);
            } catch (RuntimeException e) {
                log.warn("문서 색인 계기 처리 실패: 사업 {} ({})", projectId, summarize(e));
            }
        });
    }
}
