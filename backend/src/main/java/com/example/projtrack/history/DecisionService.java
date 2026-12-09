package com.example.projtrack.history;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.policy.UserContext;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.collab.WatcherService;
import com.example.projtrack.history.domain.Decision;
import com.example.projtrack.history.domain.TimelineEvent;
import com.example.projtrack.history.dto.DecisionDtos;
import com.example.projtrack.history.repository.DecisionRepository;
import com.example.projtrack.project.member.ParticipantLookup;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 결정 로그 (design 4.4, slice-collab-work §E).
 *
 * <ul>
 *   <li>조회: 조회 권한. 등록·변경·폐기: <b>활성 PM만</b> (PMO 제외, 결정 확정은 PM)</li>
 *   <li>등록 → 타임라인 DECISION (중요도 2), decision.event_id로 1:1 연결</li>
 *   <li>변경: 결정을 고치지 않고 새 결정을 등록, 이전 결정은 CHANGED + successor</li>
 *   <li>폐기: 사유 필수 → DECISION_DISCARDED</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class DecisionService {

    private final DecisionRepository decisionRepo;
    private final ProjectAccessChecker accessChecker;
    private final HistoryRecorder recorder;
    private final ParticipantLookup participants;
    private final WatcherService watcherService;
    private final Clock clock;

    /** 최신 결정부터. validOnly면 유효한 결정만 */
    public List<DecisionDtos.Response> list(Long projectId, boolean validOnly) {
        accessChecker.checkRead(projectId);
        List<Decision> all = decisionRepo.findByProjectIdOrderByDecisionDateDescDecisionIdDesc(projectId);
        Map<Long, Decision> byId = all.stream().collect(Collectors.toMap(Decision::getDecisionId, Function.identity()));
        Map<Long, Decision> predecessorOf = all.stream().filter(d -> d.getSuccessorId() != null)
            .collect(Collectors.toMap(Decision::getSuccessorId, Function.identity(), (a, b) -> a));
        return all.stream()
            .filter(d -> !validOnly || "VALID".equals(d.getStatus()))
            .map(d -> toResponse(d, predecessorOf.get(d.getDecisionId()), byId.get(d.getSuccessorId())))
            .toList();
    }

    public DecisionDtos.Response get(Long projectId, Long decisionId) {
        accessChecker.checkRead(projectId);
        return toResponse(load(projectId, decisionId));
    }

    @Transactional
    public DecisionDtos.Response create(Long projectId, DecisionDtos.Create req) {
        UserContext pm = accessChecker.checkActivePm(projectId);
        if (req.content() == null || req.content().isBlank()) {
            throw new IllegalArgumentException("결정 내용이 필요합니다.");
        }
        if (req.reason() == null || req.reason().isBlank()) {
            throw new IllegalArgumentException("선택 이유가 필요합니다. (결정은 이유와 함께)");
        }
        Decision prior = null;
        if (req.replacesDecisionId() != null) {
            prior = load(projectId, req.replacesDecisionId());
            if (!"VALID".equals(prior.getStatus())) {
                throw new IllegalArgumentException("유효한 결정만 변경할 수 있습니다.");
            }
        }

        Decision d = new Decision();
        d.setProjectId(projectId);
        d.setDecisionDate(req.decisionDate() != null ? req.decisionDate() : LocalDate.now(clock));
        d.setContent(req.content().strip());
        d.setBackground(blankToNull(req.background()));
        d.setAlternatives(blankToNull(req.alternatives()));
        d.setReason(req.reason().strip());
        d.setImpact(blankToNull(req.impact()));
        Long deciderId = req.deciderUserId() != null ? req.deciderUserId() : pm.userId();
        AppUser decider = participants.requireActiveParticipant(projectId, deciderId);
        d.setDeciderUserId(decider.getUserId());
        d.setDecider(decider.getDisplayName());
        decisionRepo.saveAndFlush(d);

        String summary = (prior == null ? "" : "결정 변경: ") + d.getContent();
        TimelineEvent ev = recorder.record(projectId, "DECISION", summary,
            prior == null ? null : Map.of("decision", prior.getContent()),
            Map.of("decision", d.getContent()),
            d.getReason(), "DECISION", d.getDecisionId(), HistoryRecorder.IMPORTANCE_MAJOR);
        if (ev != null) {
            ev.setEventDate(d.getDecisionDate());
            d.setEventId(ev.getEventId());
        }
        if (prior != null) {
            prior.setStatus("CHANGED");
            prior.setSuccessorId(d.getDecisionId());
        }
        watcherService.add(projectId, "DECISION", d.getDecisionId(), pm.userId());
        return toResponse(d);
    }

    @Transactional
    public DecisionDtos.Response discard(Long projectId, Long decisionId, String reason) {
        accessChecker.checkActivePm(projectId);
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("폐기 사유가 필요합니다.");
        }
        Decision d = load(projectId, decisionId);
        if (!"VALID".equals(d.getStatus())) {
            throw new IllegalArgumentException("유효한 결정만 폐기할 수 있습니다.");
        }
        d.setStatus("DISCARDED");
        d.setDiscardedReason(reason.strip());
        recorder.record(projectId, "DECISION_DISCARDED", "결정 폐기: " + d.getContent(),
            Map.of("status", "VALID"), Map.of("status", "DISCARDED"),
            d.getDiscardedReason(), "DECISION", decisionId);
        return toResponse(d);
    }

    // -------------------------------------------------------------------------

    private Decision load(Long projectId, Long decisionId) {
        return decisionRepo.findById(decisionId)
            .filter(d -> d.getProjectId().equals(projectId))
            .orElseThrow(() -> new NoSuchElementException("Decision not found: " + decisionId));
    }

    private DecisionDtos.Response toResponse(Decision d) {
        Decision pred = decisionRepo.findBySuccessorId(d.getDecisionId()).orElse(null);
        Decision succ = d.getSuccessorId() == null ? null : decisionRepo.findById(d.getSuccessorId()).orElse(null);
        return toResponse(d, pred, succ);
    }

    private static DecisionDtos.Response toResponse(Decision d, Decision pred, Decision succ) {
        return new DecisionDtos.Response(
            d.getDecisionId(), d.getDecisionDate(), d.getContent(), d.getBackground(), d.getAlternatives(),
            d.getReason(), d.getDecider(), d.getDeciderUserId(), d.getImpact(), d.getStatus(), d.getDiscardedReason(),
            ref(pred), ref(succ), d.getEventId());
    }

    private static DecisionDtos.DecisionRef ref(Decision d) {
        return d == null ? null : new DecisionDtos.DecisionRef(d.getDecisionId(), d.getDecisionDate(), d.getContent(), d.getStatus());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
