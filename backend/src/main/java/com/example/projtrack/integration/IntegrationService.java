package com.example.projtrack.integration;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.briefing.BriefingService;
import com.example.projtrack.briefing.dto.BriefingDtos;
import com.example.projtrack.budget.BudgetService;
import com.example.projtrack.budget.domain.Payment;
import com.example.projtrack.budget.repository.PaymentRepository;
import com.example.projtrack.collab.domain.DocumentLink;
import com.example.projtrack.collab.domain.DocumentRef;
import com.example.projtrack.collab.repository.DocumentLinkRepository;
import com.example.projtrack.collab.repository.DocumentRefRepository;
import com.example.projtrack.gov.ObligationService;
import com.example.projtrack.gov.dto.ObligationDtos;
import com.example.projtrack.history.DecisionService;
import com.example.projtrack.history.HistoryRecorder;
import com.example.projtrack.history.IssueService;
import com.example.projtrack.history.TimelineService;
import com.example.projtrack.history.domain.TimelineEvent;
import com.example.projtrack.history.dto.DecisionDtos;
import com.example.projtrack.history.dto.IssueResponse;
import com.example.projtrack.history.dto.TimelineDtos;
import com.example.projtrack.history.repository.TimelineEventRepository;
import com.example.projtrack.integration.dto.IntegrationDtos;
import com.example.projtrack.project.ProjectService;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.member.ProjectMemberService;
import com.example.projtrack.project.repository.ProjectRepository;
import com.example.projtrack.weekly.WeeklyUpdateService;
import com.example.projtrack.weekly.dto.WeeklyDtos;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 연동 API (slice-integration.md §B·§D). 기존 서비스를 그대로 불러 권한 판정·기록 규칙을 같게 한다.
 *
 * <ul>
 *   <li>기밀 사업은 목록·조회·등록 모두에서 뺀다 (I-6). 있는지도 알리지 않게 404</li>
 *   <li>예산 금액은 주지 않는다 (I-5): 집행률·지연 건수만, 타임라인 전·후 상태의 금액도 지운다</li>
 *   <li>등록은 요청 사용자의 쓰기 권한이 있어야 하고, 출처 AUTO·중요도 1·외부 ID로 재전송 안전 (I-7)</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrationService {

    static final int MAX_EXTERNAL_ID = 100;

    private final IntegrationProperties props;
    private final ProjectRepository projectRepo;
    private final ProjectService projectService;
    private final ProjectMemberService memberService;
    private final ProjectAccessChecker accessChecker;
    private final TimelineService timelineService;
    private final DecisionService decisionService;
    private final IssueService issueService;
    private final ObligationService obligationService;
    private final BudgetService budgetService;
    private final BriefingService briefingService;
    private final WeeklyUpdateService weeklyService;
    private final HistoryRecorder history;
    private final TimelineEventRepository eventRepo;
    private final DocumentLinkRepository linkRepo;
    private final DocumentRefRepository refRepo;
    private final PaymentRepository paymentRepo;
    private final Clock clock;

    // =========================================================================
    // 조회
    // =========================================================================

    @Transactional(readOnly = true)
    public List<IntegrationDtos.ProjectRow> projects(String q, String type, String status) {
        LocalDate today = LocalDate.now(clock);
        String needle = q == null || q.isBlank() ? null : q.strip().toLowerCase(Locale.ROOT);
        return projectService.listProjectSummaries().stream()
            .filter(d -> !d.masked() && !isSecret(d.project()))
            .filter(d -> needle == null || d.project().getName().toLowerCase(Locale.ROOT).contains(needle))
            .filter(d -> type == null || type.isBlank() || type.equals(d.project().getType()))
            .filter(d -> status == null || status.isBlank() || status.equals(d.statusSignal().status()))
            .map(d -> row(d, today))
            .toList();
    }

    @Transactional(readOnly = true)
    public IntegrationDtos.ProjectDetail project(Long projectId) {
        Project p = visible(projectId);
        ProjectService.ProjectHomeData home = projectService.getHome(projectId);   // checkRead
        LocalDate today = LocalDate.now(clock);
        var summary = projectService.listProjectSummaries().stream()
            .filter(d -> d.project().getProjectId().equals(projectId)).findFirst()
            .orElseThrow(() -> new NoSuchElementException("Project not found: " + projectId));
        return new IntegrationDtos.ProjectDetail(row(summary, today), p.getSummary(), home.meta().ownerDeptName(),
            memberService.list(projectId).stream().filter(m -> m.active())
                .map(m -> new IntegrationDtos.Person(m.userId(), m.displayName(), m.deptName(), m.role())).toList(),
            home.recentEvents().stream().map(e -> new IntegrationDtos.RecentEvent(e.getEventId(), e.getEventDate(),
                e.getType(), e.getSummary())).toList());
    }

    @Transactional(readOnly = true)
    public IntegrationDtos.Linked<TimelineDtos.Page> timeline(Long projectId, LocalDate from, LocalDate to,
                                                               Collection<String> types, String q, boolean major,
                                                               int page, Integer size) {
        visible(projectId);
        return linked(projectId, "/timeline",
            timelineService.listWithoutAmounts(projectId, from, to, types, q, major, page, size));
    }

    @Transactional(readOnly = true)
    public IntegrationDtos.Linked<List<DecisionDtos.Response>> decisions(Long projectId, boolean validOnly) {
        visible(projectId);
        return linked(projectId, "/decisions", decisionService.list(projectId, validOnly));
    }

    @Transactional(readOnly = true)
    public IntegrationDtos.Linked<List<IssueResponse>> issues(Long projectId, String status) {
        visible(projectId);
        return linked(projectId, "/issues", issueService.list(projectId, status));
    }

    @Transactional(readOnly = true)
    public IntegrationDtos.Linked<List<ObligationDtos.Item>> obligations(Long projectId) {
        visible(projectId);
        return linked(projectId, "/gov", obligationService.list(projectId).items());
    }

    @Transactional(readOnly = true)
    public IntegrationDtos.BudgetRate budgetRate(Long projectId) {
        visible(projectId);
        var o = budgetService.overview(projectId, BudgetService.Filter.NONE);
        return new IntegrationDtos.BudgetRate(
            o.summary().executionRate() == null ? null : o.summary().executionRate().doubleValue(),
            o.summary().delayed(), o.totalCount(), url(projectId, "/budget"));
    }

    @Transactional(readOnly = true)
    public IntegrationDtos.Linked<BriefingDtos.Briefing> briefing(Long projectId) {
        visible(projectId);
        return linked(projectId, "/briefing", briefingService.build(projectId));
    }

    // =========================================================================
    // 등록
    // =========================================================================

    @Transactional
    public IntegrationDtos.Recorded meeting(Long projectId, IntegrationDtos.MeetingRequest req) {
        visible(projectId);
        accessChecker.checkWrite(projectId);
        String title = required(req.title(), "회의 제목");
        String externalId = externalId(req.externalId());
        Optional<TimelineEvent> existing = existing(projectId, externalId);
        if (existing.isPresent()) return recorded(projectId, existing.get(), false);
        String url = httpUrl(req.url());
        TimelineEvent e = history.recordIntegration(projectId, "MEETING", "회의: " + clip(title, 200),
            blankToNull(req.summary()), date(req.date()), null, null, externalId);
        if (url != null) attach(projectId, e.getEventId(), "회의록: " + clip(title, 280), url);
        log.info("연동 회의록 등록: projectId={} eventId={} externalId={}", projectId, e.getEventId(), externalId);
        return recorded(projectId, e, true);
    }

    @Transactional
    public IntegrationDtos.Recorded approval(Long projectId, IntegrationDtos.ApprovalRequest req) {
        visible(projectId);
        accessChecker.checkWrite(projectId);
        String title = required(req.title(), "결재 제목");
        String docNo = required(req.docNo(), "결재 문서 번호");
        String externalId = externalId(req.externalId());
        Optional<TimelineEvent> existing = existing(projectId, externalId);
        if (existing.isPresent()) return recorded(projectId, existing.get(), false);
        String url = httpUrl(req.url());
        Payment payment = null;
        if (req.paymentId() != null) {
            payment = paymentRepo.findById(req.paymentId())
                .filter(x -> x.getProjectId().equals(projectId))
                .orElseThrow(() -> new NoSuchElementException("집행 항목이 없습니다: " + req.paymentId()));
        }
        TimelineEvent e = history.recordIntegration(projectId, "APPROVAL_DONE",
            "결재 완료: " + clip(title, 200) + " (" + clip(docNo, 60) + ")", null, date(req.date()),
            payment == null ? null : "PAYMENT", payment == null ? null : payment.getPaymentId(), externalId);
        if (url != null) attach(projectId, e.getEventId(), "결재: " + clip(title, 280), url);
        if (payment != null && payment.getApprovalDocNo() == null && payment.getApprovalDocUrl() == null) {
            payment.setApprovalDocNo(clip(docNo, 100));
            payment.setApprovalDocUrl(url);
            log.info("연동 결재 연결: paymentId={} docNo={}", payment.getPaymentId(), docNo);
        }
        log.info("연동 결재 완료 등록: projectId={} eventId={} externalId={}", projectId, e.getEventId(), externalId);
        return recorded(projectId, e, true);
    }

    @Transactional
    public WeeklyDtos.Update weekly(Long projectId, WeeklyDtos.Submit req) {
        visible(projectId);
        return weeklyService.submit(projectId, req);
    }

    // =========================================================================

    /** 있는 사업이고 기밀이 아니어야 한다 (I-6). 기밀은 없는 것처럼 404 */
    private Project visible(Long projectId) {
        Project p = projectRepo.findById(projectId)
            .orElseThrow(() -> new NoSuchElementException("Project not found: " + projectId));
        if (isSecret(p)) {
            log.info("연동 요청: 기밀 사업은 연동 API에서 제외 (projectId={})", projectId);
            throw new NoSuchElementException("Project not found: " + projectId);
        }
        return p;
    }

    private static boolean isSecret(Project p) {
        return "SECRET".equals(p.getSecurityLevel());
    }

    private IntegrationDtos.ProjectRow row(ProjectService.ProjectSummaryData d, LocalDate today) {
        Project p = d.project();
        var m = d.nextMilestone();
        var o = d.nextObligation();
        return new IntegrationDtos.ProjectRow(p.getProjectId(), p.getName(), p.getType(), p.getPhase(),
            p.getStartDate(), p.getEndDate(), d.statusSignal().status(), d.statusSignal().reasons(), d.progress(),
            d.openIssueCount(),
            m == null ? null : new IntegrationDtos.NextMilestone(m.getName(), m.getPlannedDate(),
                ChronoUnit.DAYS.between(m.getPlannedDate(), today)),
            o == null ? null : new IntegrationDtos.NextObligation(o.getTitle(), o.getDeadline(),
                ChronoUnit.DAYS.between(o.getDeadline(), today)),
            d.evidenceMissing(), url(p.getProjectId(), ""));
    }

    private <T> IntegrationDtos.Linked<T> linked(Long projectId, String sub, T data) {
        return new IntegrationDtos.Linked<>(url(projectId, sub), data);
    }

    String url(Long projectId, String sub) {
        return props.webBaseUrl() + "/projects/" + projectId + sub;
    }

    private Optional<TimelineEvent> existing(Long projectId, String externalId) {
        return externalId == null ? Optional.empty() : eventRepo.findByProjectProjectIdAndExternalRef(projectId, externalId);
    }

    private IntegrationDtos.Recorded recorded(Long projectId, TimelineEvent e, boolean created) {
        if (!created) {
            log.info("연동 재전송 무시: projectId={} externalId={} eventId={}", projectId, e.getExternalRef(), e.getEventId());
        }
        return new IntegrationDtos.Recorded(e.getEventId(), created, url(projectId, "/timeline"));
    }

    private void attach(Long projectId, Long eventId, String title, String url) {
        DocumentLink d = new DocumentLink();
        d.setProjectId(projectId);
        d.setTitle(title);
        d.setSource("URL");
        d.setOriginalUrl(url);
        d.setRegisteredAt(LocalDate.now(clock));
        linkRepo.saveAndFlush(d);
        refRepo.save(new DocumentRef(d.getDocumentId(), "EVENT", eventId));
    }

    private LocalDate date(LocalDate d) {
        LocalDate today = LocalDate.now(clock);
        if (d == null) return today;
        if (d.isAfter(today)) throw new IllegalArgumentException("미래 날짜로 기록할 수 없습니다: " + d);
        return d;
    }

    private static String externalId(String id) {
        if (id == null || id.isBlank()) return null;
        String s = id.strip();
        if (s.length() > MAX_EXTERNAL_ID) throw new IllegalArgumentException("externalId는 100자 이내입니다.");
        return s;
    }

    private static String httpUrl(String url) {
        if (url == null || url.isBlank()) return null;
        String s = url.strip();
        if (!(s.startsWith("http://") || s.startsWith("https://")) || s.length() > 2000) {
            throw new IllegalArgumentException("링크는 http 또는 https 주소만 쓸 수 있습니다.");
        }
        return s;
    }

    private static String required(String v, String label) {
        if (v == null || v.isBlank()) throw new IllegalArgumentException(label + "을(를) 입력하세요.");
        return v.strip();
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.strip();
    }

    private static String clip(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}
