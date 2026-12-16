package com.example.projtrack.docqa.search;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.audit.AuditRecorder;
import com.example.projtrack.docqa.DocQaProperties;
import com.example.projtrack.docqa.event.DocSourceChangedEvent;
import com.example.projtrack.docqa.index.DocIndexStore;
import com.example.projtrack.docqa.web.DocQaDtos.AskResponse;
import com.example.projtrack.docqa.web.DocQaDtos.FileResponse;
import com.example.projtrack.docqa.web.DocQaDtos.MatchRange;
import com.example.projtrack.docqa.web.DocQaDtos.Passage;
import com.example.projtrack.docqa.web.DocQaDtos.StatusResponse;
import com.example.projtrack.docqa.web.DocQaRateLimiter;
import com.example.projtrack.docqa.web.DocQaUnavailableException;
import com.example.projtrack.nas.NasFileRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 증적 챗봇 Q-a2: 본문 검색·색인 현황 (slice-evidence-qa.md §B·§D·§F).
 *
 * <ul>
 *   <li>권한: 사업 조회 권한(참여자·소관 팀장·PMO 일반 사업). PMO 비참여 조회는 감사 로그 {@code via: DOCQA}</li>
 *   <li>기밀 사업은 403(SECRET), 색인이 꺼져 있으면 409(OFF), 분당 질문 수 초과는 429</li>
 *   <li>금액 민감 문단은 예산 금액 권한자만. SQL에서 거르고 뺀 수만 알린다 (Q-5)</li>
 *   <li>질문 본문은 저장하지 않고 로그에도 남기지 않는다 (Q-6)</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocQaService {

    public static final String INTENT_FILE_SEARCH = "FILE_SEARCH";
    static final String VIA = "DOCQA";
    static final int CANDIDATES = 50;
    static final int RESULTS = 5;
    static final int PER_FILE = 2;
    private static final Set<String> PROBLEM_STATUSES = Set.of("FAILED", "SKIPPED");

    private final ProjectAccessChecker access;
    private final DocIndexStore store;
    private final DocQaProperties props;
    private final DocQaRateLimiter rateLimiter;
    private final NasFileRegistry registry;
    private final ApplicationEventPublisher events;
    private final com.example.projtrack.docqa.index.DocIndexService indexService;

    @Transactional(readOnly = true)
    public AskResponse ask(Long projectId, String question) {
        AuditRecorder.markVia(VIA);
        access.checkRead(projectId);
        requireNotSecret(projectId);
        if (!props.enabled()) throw DocQaUnavailableException.off();
        long userId = access.requireActiveUser().userId();
        if (!rateLimiter.tryAcquire(userId)) throw DocQaUnavailableException.rateLimited();

        long started = System.nanoTime();
        PassageRanker.Query q = PassageRanker.parse(question, props.stopwords());
        if (q.isEmpty()) {
            return answer("두 글자 이상의 단어로 물어봐 주세요. 예: \"검수조서 납품일\"", List.of(), 0);
        }
        boolean amountVisible = access.canViewBudgetAmount(projectId);
        String tsquery = DocIndexStore.orQuery(q.tokens());
        List<DocIndexStore.Hit> hits = store.search(projectId, tsquery, amountVisible, CANDIDATES);
        int excluded = amountVisible ? 0 : store.countSensitiveHits(projectId, tsquery);

        Map<Long, DocIndexStore.Hit> byId = hits.stream()
            .collect(Collectors.toMap(DocIndexStore.Hit::chunkId, Function.identity()));
        List<PassageRanker.Candidate> picked = PassageRanker.select(q, hits.stream()
            .map(h -> new PassageRanker.Candidate(h.chunkId(), h.fileId(), h.fileName(), h.locator(), h.content(), h.rank()))
            .toList(), RESULTS, PER_FILE);
        List<Passage> passages = picked.stream().map(c -> {
            DocIndexStore.Hit h = byId.get(c.chunkId());
            String key = registry.register(projectId, Path.of(h.nasPath()));
            return new Passage(h.fileName(), h.nasPath(), key, h.locator(), h.content(),
                PassageRanker.matches(q, h.content()).stream().map(m -> new MatchRange(m.start(), m.length())).toList());
        }).toList();

        // 질문 본문 없이 결과 건수·시간만 (Q-6)
        log.info("증적 챗봇 본문 검색: 사업 {}, 결과 {}건, 금액 제외 {}건, {}ms", projectId, passages.size(), excluded,
            (System.nanoTime() - started) / 1_000_000);
        return answer(message(projectId, passages.size(), excluded), passages, excluded);
    }

    private String message(long projectId, int found, int excluded) {
        if (found > 0) {
            return "파일 본문에서 관련 문단 " + found + "개를 찾았습니다. 판단은 원본을 확인하세요.";
        }
        if (store.folderCount(projectId) == 0) {
            return "이 사업에는 등록된 폴더가 없어 찾을 파일이 없습니다. 폴더를 먼저 등록해 주세요.";
        }
        if (store.counts(projectId).indexed() == 0) {
            return "아직 색인된 파일이 없습니다. 색인이 끝나면 다시 물어봐 주세요.";
        }
        if (excluded > 0) {
            return "볼 수 있는 자료에서는 찾지 못했습니다. 금액 권한이 필요한 자료 " + excluded + "건은 제외했습니다.";
        }
        return "파일 본문에서 찾지 못했습니다. 다른 단어로 물어봐 주세요.";
    }

    private static AskResponse answer(String message, List<Passage> passages, int excluded) {
        return new AskResponse(INTENT_FILE_SEARCH, message, List.of(), passages, List.of(), List.of(), excluded);
    }

    @Transactional(readOnly = true)
    public StatusResponse status(Long projectId) {
        AuditRecorder.markVia(VIA);
        access.checkRead(projectId);
        requireNotSecret(projectId);
        DocIndexStore.Counts c = store.counts(projectId);
        String reason = !props.enabled() ? "OFF" : store.folderCount(projectId) == 0 ? "NO_FOLDER" : null;
        boolean canReindex = access.isActivePm(projectId)
            && !store.projectState(projectId).map(DocIndexStore.ProjectState::archived).orElse(true);
        return new StatusResponse(props.enabled(), c.indexed(), c.pending(), c.failed(), c.skipped(),
            c.lastIndexedAt(), reason, canReindex);
    }

    /** 색인되지 않은 파일과 이유 (활성 PM) */
    @Transactional(readOnly = true)
    public List<FileResponse> problemFiles(Long projectId, String status) {
        access.checkActivePm(projectId);
        requireNotSecret(projectId);
        String s = status == null ? "FAILED" : status.strip().toUpperCase(java.util.Locale.ROOT);
        if (!PROBLEM_STATUSES.contains(s)) throw new IllegalArgumentException("status는 FAILED 또는 SKIPPED입니다.");
        return store.problemFiles(projectId, s).stream()
            .map(f -> new FileResponse(f.fileId(), f.fileName(), f.nasPath(), f.status(), f.skipReason(), f.error(),
                f.sizeBytes(), f.modifiedAt()))
            .toList();
    }

    /** 사업 전체 다시 색인 (활성 PM, 보관 사업 제외). 커밋 뒤 색인 작업 스레드가 훑는다 → 202 */
    @Transactional
    public void reindex(Long projectId) {
        access.checkActivePm(projectId);
        access.requireNotArchived(projectId);
        requireNotSecret(projectId);
        if (!props.enabled()) throw DocQaUnavailableException.off();
        int n = store.resetVersion(projectId);
        log.info("증적 색인 다시 색인 요청: 사업 {}, 파일 {}건", projectId, n);
        events.publishEvent(new DocSourceChangedEvent(projectId));
    }

    // ---------------------------------------------------------------- 관리자 (SYS_ADMIN, 사업 내용 없음)

    @Transactional(readOnly = true)
    public com.example.projtrack.docqa.web.DocQaDtos.AdminStatus adminStatus() {
        access.checkAdmin();
        var projects = store.countsByProject().stream()
            .map(c -> new com.example.projtrack.docqa.web.DocQaDtos.AdminProject(c.projectId(), c.indexed(), c.pending(),
                c.failed(), c.skipped(), c.chunks()))
            .toList();
        return new com.example.projtrack.docqa.web.DocQaDtos.AdminStatus(props.enabled(),
            projects.stream().mapToInt(com.example.projtrack.docqa.web.DocQaDtos.AdminProject::pending).sum(),
            projects.stream().mapToInt(com.example.projtrack.docqa.web.DocQaDtos.AdminProject::failed).sum(), projects);
    }

    /** 첫 색인 전 미리보기. 색인이 꺼져 있어도 된다. 파일명·본문은 내보내지 않는다 */
    public com.example.projtrack.docqa.index.DocIndexService.Estimate estimate() {
        access.checkAdmin();
        return indexService.estimate();
    }

    private void requireNotSecret(Long projectId) {
        var state = store.projectState(projectId).orElseThrow(() -> new NoSuchElementException("Project not found: " + projectId));
        if (state.secret()) throw DocQaUnavailableException.secret();
    }
}
