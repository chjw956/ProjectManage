package com.example.projtrack.gov;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.policy.ProjectScope;
import com.example.projtrack.gov.domain.GovGrant;
import com.example.projtrack.gov.domain.Obligation;
import com.example.projtrack.gov.dto.ObligationDtos;
import com.example.projtrack.gov.repository.GovGrantRepository;
import com.example.projtrack.gov.repository.ObligationRepository;
import com.example.projtrack.history.HistoryRecorder;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 정부사업 의무 일정 (design 4.6, slice-evidence.md §A·§B). 정부사업(GOV)이 아니면 404.
 *
 * <ul>
 *   <li>조회: 사업 조회 권한. 쓰기(등록·수정·완료·취소·삭제): 활성 PM</li>
 *   <li>상태·D-day는 계산 ({@link ObligationCalculator})</li>
 *   <li>이력: 기한 변경·완료 취소·삭제는 사유 필수 / 완료 처리는 사유 없이 OBLIGATION_DONE(중요도 2) / 등록은 기록 없음</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class ObligationService {

    static final String REF = "OBLIGATION";
    private static final Map<String, String> TYPE_LABEL = Map.of(
        "REPORT", "보고", "SETTLEMENT", "정산", "OUTCOME", "성과 보고", "OTHER", "기타");

    private final ProjectRepository projectRepo;
    private final GovGrantRepository grantRepo;
    private final ObligationRepository obligationRepo;
    private final ProjectAccessChecker accessChecker;
    private final HistoryRecorder recorder;
    private final JdbcTemplate jdbc;
    private final com.example.projtrack.evidence.EvidenceService evidenceService;
    private final Clock clock;

    // =========================================================================
    // 조회
    // =========================================================================

    public ObligationDtos.ListResponse list(Long projectId) {
        accessChecker.checkRead(projectId);
        Project p = requireGov(projectId);
        LocalDate today = LocalDate.now(clock);
        Optional<GovGrant> g = grantRepo.findByProjectId(projectId);
        List<ObligationDtos.Item> items = g.map(grant -> obligationRepo
                .findByGrantIdOrderByDeadlineAscObligationIdAsc(grant.getGrantId()).stream()
                .map(o -> toItem(o, p, today)).toList())
            .orElse(List.of());
        return new ObligationDtos.ListResponse(items, accessChecker.isActivePm(projectId), g.isPresent());
    }

    /**
     * 전체 캘린더: 요청자가 <b>조회할 수 있는</b> 정부사업의 의무 일정만 (기밀은 참여자·열람 권한이 있을 때만).
     * 일정이 있는 사업마다 권한 판정을 다시 거친다 — PMO의 비참여 사업 조회는 감사 로그.
     */
    public List<ObligationDtos.Item> calendar(LocalDate from, LocalDate to) {
        accessChecker.requireActiveUser();
        if (from == null || to == null || to.isBefore(from)) {
            throw new IllegalArgumentException("기간(from·to)이 필요하고, 끝이 시작보다 앞설 수 없습니다.");
        }
        if (from.plusDays(400).isBefore(to)) {
            throw new IllegalArgumentException("기간은 400일 이내로 조회하세요.");
        }
        List<Project> gov = projectRepo.findAll().stream()
            .filter(p -> "GOV".equals(p.getType()) && !p.isArchived()).toList();   // 보관 사업은 캘린더 제외
        Map<Long, ProjectScope> scopes = accessChecker.scopeOf(gov);
        Map<Long, Project> visible = gov.stream()
            .filter(p -> scopes.getOrDefault(p.getProjectId(), ProjectScope.NONE).canRead())
            .collect(Collectors.toMap(Project::getProjectId, Function.identity()));
        if (visible.isEmpty()) return List.of();

        Map<Long, Long> projectOfGrant = grantRepo.findAll().stream()
            .filter(g -> visible.containsKey(g.getProjectId()))
            .collect(Collectors.toMap(GovGrant::getGrantId, GovGrant::getProjectId));
        if (projectOfGrant.isEmpty()) return List.of();

        LocalDate today = LocalDate.now(clock);
        List<Obligation> found = obligationRepo.findByGrantIdInAndDeadlineBetweenOrderByDeadlineAscObligationIdAsc(
            projectOfGrant.keySet(), from, to);
        found.stream().map(o -> projectOfGrant.get(o.getGrantId())).distinct()
            .forEach(accessChecker::checkRead);
        return found.stream()
            .map(o -> toItem(o, visible.get(projectOfGrant.get(o.getGrantId())), today))
            .toList();
    }

    /** 상태 신호용 기한 초과 건수 */
    public int overdueCount(Long projectId) {
        return (int) obligationRepo.countOverdue(projectId, LocalDate.now(clock));
    }

    // =========================================================================
    // 쓰기 (활성 PM)
    // =========================================================================

    @Transactional
    public ObligationDtos.Item create(Long projectId, ObligationDtos.Request req) {
        accessChecker.checkActivePm(projectId);
        Project p = requireGov(projectId);
        GovGrant g = grantRepo.findByProjectId(projectId)
            .orElseThrow(() -> new IllegalArgumentException("협약 정보를 먼저 등록하세요."));
        Obligation o = new Obligation();
        o.setGrantId(g.getGrantId());
        apply(req, o);
        obligationRepo.save(o);
        evidenceService.addDefaultsFor(projectId, REF, o.getObligationId());   // 기본 증빙 미제출로 (V-3)
        return toItem(o, p, LocalDate.now(clock));
    }

    @Transactional
    public ObligationDtos.Item update(Long projectId, Long obligationId, ObligationDtos.Request req) {
        accessChecker.checkActivePm(projectId);
        Project p = requireGov(projectId);
        Obligation o = load(projectId, obligationId);
        LocalDate before = o.getDeadline();
        boolean deadlineChanged = !before.equals(req.deadline());
        if (deadlineChanged) {
            requireReason(req.reason(), "기한을 바꾸려면 사유가 필요합니다.");
        }
        apply(req, o);
        obligationRepo.save(o);
        if (deadlineChanged) {
            // 새 기한 기준으로 30·14·7일 알림을 다시 보낸다
            jdbc.update("DELETE FROM obligation_reminder WHERE obligation_id = ?", o.getObligationId());
            recorder.record(projectId, "OBLIGATION_CHANGED", o.getTitle() + ": 기한 " + before + " → " + o.getDeadline(),
                Map.of("deadline", before.toString()), Map.of("deadline", o.getDeadline().toString()),
                req.reason().strip(), REF, o.getObligationId());
        }
        return toItem(o, p, LocalDate.now(clock));
    }

    @Transactional
    public ObligationDtos.Item complete(Long projectId, Long obligationId, ObligationDtos.CompleteRequest req) {
        accessChecker.checkActivePm(projectId);
        Project p = requireGov(projectId);
        Obligation o = load(projectId, obligationId);
        if (o.getDoneDate() != null) {
            throw new IllegalArgumentException("이미 완료된 의무 일정입니다.");
        }
        LocalDate today = LocalDate.now(clock);
        LocalDate done = req == null || req.doneDate() == null ? today : req.doneDate();
        if (done.isAfter(today)) {
            throw new IllegalArgumentException("완료일은 오늘 이후일 수 없습니다.");
        }
        String url = req == null ? null : blankToNull(req.submissionUrl());
        if (url != null && !(url.startsWith("http://") || url.startsWith("https://"))) {
            throw new IllegalArgumentException("제출본 링크는 http 또는 https 주소만 쓸 수 있습니다.");
        }
        o.setDoneDate(done);
        o.setSubmissionUrl(url);
        obligationRepo.save(o);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("doneDate", done.toString());
        after.put("submissionUrl", url);
        recorder.record(projectId, "OBLIGATION_DONE", o.getTitle() + " 제출 완료", null, after,
            null, REF, o.getObligationId(), 2);
        return toItem(o, p, today);
    }

    @Transactional
    public ObligationDtos.Item reopen(Long projectId, Long obligationId, String reason) {
        accessChecker.checkActivePm(projectId);
        requireReason(reason, "완료를 취소하려면 사유가 필요합니다.");
        Project p = requireGov(projectId);
        Obligation o = load(projectId, obligationId);
        if (o.getDoneDate() == null) {
            throw new IllegalArgumentException("완료되지 않은 의무 일정입니다.");
        }
        Map<String, Object> before = Map.of("doneDate", o.getDoneDate().toString());
        o.setDoneDate(null);
        o.setSubmissionUrl(null);
        obligationRepo.save(o);
        recorder.record(projectId, "OBLIGATION_CHANGED", o.getTitle() + ": 완료 취소", before, null,
            reason.strip(), REF, o.getObligationId());
        return toItem(o, p, LocalDate.now(clock));
    }

    @Transactional
    public void delete(Long projectId, Long obligationId, String reason) {
        accessChecker.checkActivePm(projectId);
        requireReason(reason, "삭제 사유가 필요합니다.");
        Obligation o = load(projectId, obligationId);
        evidenceService.deleteFor(REF, List.of(o.getObligationId()));
        obligationRepo.delete(o);
        recorder.record(projectId, "OBLIGATION_DELETED",
            o.getTitle() + " (" + label(o.getType()) + ", 기한 " + o.getDeadline() + ") 삭제",
            Map.of("deadline", o.getDeadline().toString()), null, reason.strip(), REF, o.getObligationId());
    }

    // =========================================================================
    // 내부
    // =========================================================================

    private Project requireGov(Long projectId) {
        return projectRepo.findById(projectId)
            .filter(p -> "GOV".equals(p.getType()))
            .orElseThrow(() -> new NoSuchElementException("정부사업이 아닙니다: " + projectId));
    }

    private Obligation load(Long projectId, Long obligationId) {
        requireGov(projectId);
        Long grantId = grantRepo.findByProjectId(projectId).map(GovGrant::getGrantId).orElse(null);
        return obligationRepo.findById(obligationId)
            .filter(o -> o.getGrantId().equals(grantId))
            .orElseThrow(() -> new NoSuchElementException("Obligation not found: " + obligationId));
    }

    private static void apply(ObligationDtos.Request req, Obligation o) {
        o.setType(req.type());
        o.setTitle(req.title().strip());
        o.setDeadline(req.deadline());
        o.setMemo(blankToNull(req.memo()));
    }

    static ObligationDtos.Item toItem(Obligation o, Project p, LocalDate today) {
        return new ObligationDtos.Item(o.getObligationId(), p.getProjectId(), p.getName(), o.getType(), o.getTitle(),
            o.getDeadline(), o.getDoneDate(), o.getSubmissionUrl(), o.getMemo(),
            ObligationCalculator.status(o.getDeadline(), o.getDoneDate(), today).name(),
            ObligationCalculator.dDay(o.getDeadline(), today));
    }

    public static String label(String type) {
        return TYPE_LABEL.getOrDefault(type, type);
    }

    private static void requireReason(String reason, String message) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException(message);
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
