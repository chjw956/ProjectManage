package com.example.projtrack.docqa.search;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.audit.AuditRecorder;
import com.example.projtrack.docqa.DocQaProperties;
import com.example.projtrack.docqa.event.DocSourceChangedEvent;
import com.example.projtrack.docqa.index.DocIndexStore;
import com.example.projtrack.docqa.answer.AnswerTexts;
import com.example.projtrack.docqa.answer.DocQaDictionary;
import com.example.projtrack.docqa.answer.RuleAnswerer;
import com.example.projtrack.docqa.interpret.QuestionInterpreter;
import com.example.projtrack.docqa.interpret.QuestionInterpreter.Entry;
import com.example.projtrack.docqa.interpret.QuestionInterpreter.Interpretation;
import com.example.projtrack.docqa.interpret.QuestionInterpreter.Kind;
import com.example.projtrack.docqa.web.DocQaDtos.Action;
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
import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.example.projtrack.docqa.interpret.QuestionInterpreter.FILE_SEARCH;
import static com.example.projtrack.docqa.interpret.QuestionInterpreter.GOV_ONLY;
import static com.example.projtrack.docqa.interpret.QuestionInterpreter.RULE_INTENTS;

/**
 * 증적 챗봇: 질문 해석·규칙 응답(Q-b)·본문 검색(Q-a2)·색인 현황 (slice-evidence-qa.md §B·§C·§D·§F).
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
    private final DocQaDictionary dictionary;
    private final RuleAnswerer answerer;
    private final DocQaStats stats;
    private final Clock clock;

    @Transactional(readOnly = true)
    public AskResponse ask(Long projectId, String question) {
        return ask(projectId, question, null);
    }

    /**
     * 묻기 (Q-b): 버튼 행동이 있으면 그대로, 없으면 질문을 해석해 규칙 응답 또는 본문 검색.
     * 정부사업 전용 의도를 사내 사업에서 물으면 안내 + 본문 검색.
     */
    @Transactional(readOnly = true)
    public AskResponse ask(Long projectId, String question, Action action) {
        AuditRecorder.markVia(VIA);
        access.checkRead(projectId);
        requireNotSecret(projectId);
        if (!props.enabled()) throw DocQaUnavailableException.off();
        long userId = access.requireActiveUser().userId();
        if (!rateLimiter.tryAcquire(userId)) throw DocQaUnavailableException.rateLimited();

        long started = System.nanoTime();
        String projectType = dictionary.projectType(projectId);
        if (action != null && action.intent() == null) {
            // 추천 질문 버튼: q를 새 질문으로
            if (action.q() != null && !action.q().isBlank()) question = action.q();
            action = null;
        }
        List<Entry> dict = dictionary.load(projectId);
        Interpretation in;
        boolean fromButton = action != null;
        if (fromButton) {
            String intent = action.intent().strip().toUpperCase(Locale.ROOT);
            if (FILE_SEARCH.equals(intent)) {
                String q = action.q() == null || action.q().isBlank() ? question : action.q();
                return done(projectId, search(projectId, q), false, started);
            }
            in = fromAction(intent, action, dict);
            // 되묻기 버튼은 원래 질문을 q에 담아 온다 → "본문에서도 찾기"가 원래 질문으로 찾게
            if (action.q() != null && !action.q().isBlank()) question = action.q();
        } else {
            in = interpreter().interpret(question, dict, LocalDate.now(clock));
        }

        if (FILE_SEARCH.equals(in.intent())) {
            return done(projectId, search(projectId, question), !fromButton, started);
        }
        if (GOV_ONLY.contains(in.intent()) && !"GOV".equals(projectType)) {
            AskResponse r = search(projectId, question);
            return done(projectId, new AskResponse(FILE_SEARCH, AnswerTexts.GOV_ONLY + " " + r.message(), r.items(),
                r.passages(), r.choices(), r.followUps(), r.excludedSensitive()), true, started);
        }
        RuleAnswerer.Result r = answerer.answer(projectId, projectType, in, dict, question);
        return done(projectId, new AskResponse(in.intent(), r.message(), r.items(), List.of(), r.choices(), r.followUps(), 0),
            false, started);
    }

    /** 통계와 로그 (질문 본문 없이 의도·결과 건수·시간만, Q-6·U-3) */
    private AskResponse done(long projectId, AskResponse r, boolean fellBack, long started) {
        stats.record(r.intent(), fellBack);
        log.info("증적 챗봇 질문: 사업 {}, 의도 {}, 목록 {}건, 문단 {}건, 금액 제외 {}건, {}ms", projectId, r.intent(),
            r.items().size(), r.passages().size(), r.excludedSensitive(), (System.nanoTime() - started) / 1_000_000);
        return r;
    }

    /** 버튼 행동 → 해석 결과. 대상·증빙 유형은 그 사업 사전에 있어야 한다 (없으면 404) */
    private static Interpretation fromAction(String intent, Action action, List<Entry> dict) {
        if (!RULE_INTENTS.contains(intent)) throw new IllegalArgumentException("알 수 없는 의도입니다: " + intent);
        Map<Kind, List<Entry>> exact = new EnumMap<>(Kind.class);
        if (action.targetType() != null && !action.targetType().isBlank()) {
            Kind k = switch (action.targetType().strip().toUpperCase(Locale.ROOT)) {
                case "PAYMENT" -> Kind.PAYMENT;
                case "OBLIGATION" -> Kind.OBLIGATION;
                case "BUDGET_LINE" -> Kind.BUDGET_LINE;
                default -> throw new IllegalArgumentException("알 수 없는 대상입니다: " + action.targetType());
            };
            exact.put(k, List.of(find(dict, k, action.targetId())));
        }
        if (action.evidenceTypeId() != null) {
            exact.put(Kind.EVIDENCE_TYPE, List.of(find(dict, Kind.EVIDENCE_TYPE, action.evidenceTypeId())));
        }
        return new Interpretation(intent, exact, Map.of(), null, false, null);
    }

    private static Entry find(List<Entry> dict, Kind kind, Long id) {
        return dict.stream().filter(e -> e.kind() == kind && id != null && e.id() == id).findFirst()
            .orElseThrow(() -> new NoSuchElementException("대상을 찾을 수 없습니다: " + kind + " " + id));
    }

    private QuestionInterpreter interpreter() {
        return new QuestionInterpreter(props.intents(), props.synonyms(), props.stopwords());
    }

    /** 본문 검색 (Q-a2) */
    private AskResponse search(Long projectId, String question) {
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
        return new AskResponse(FILE_SEARCH, message, List.of(), passages, List.of(), List.of(), excluded);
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
            c.lastIndexedAt(), reason, canReindex, RuleAnswerer.suggestions(dictionary.projectType(projectId)));
    }

    /** 색인되지 않은 파일과 이유 (활성 PM) */
    @Transactional(readOnly = true)
    public List<FileResponse> problemFiles(Long projectId, String status) {
        access.checkActivePm(projectId);
        requireNotSecret(projectId);
        String s = status == null ? "FAILED" : status.strip().toUpperCase(Locale.ROOT);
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
            projects.stream().mapToInt(com.example.projtrack.docqa.web.DocQaDtos.AdminProject::failed).sum(), projects,
            stats.snapshot());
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
