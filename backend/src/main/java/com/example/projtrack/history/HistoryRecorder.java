package com.example.projtrack.history;

import com.example.projtrack.history.domain.TimelineEvent;
import com.example.projtrack.history.repository.TimelineEventRepository;
import com.example.projtrack.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 타임라인 이벤트를 기록하는 단일 창구 (history-logging 스킬 §구현 규칙 2).
 *
 * <ul>
 *   <li>이 메서드만 timeline_event를 생성한다. 각 서비스에서 직접 만들지 않는다.</li>
 *   <li>before == after (JSON 동치) 이면 기록하지 않는다.</li>
 *   <li>항상 호출자와 같은 {@code @Transactional} 안에서 실행한다.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HistoryRecorder {

    private final TimelineEventRepository eventRepo;
    private final ProjectRepository projectRepo;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    static final String SYSTEM_AUTHOR = "system";

    public static final int IMPORTANCE_ROUTINE = 0;
    public static final int IMPORTANCE_NORMAL = 1;
    public static final int IMPORTANCE_MAJOR = 2;

    /**
     * @param projectId   소속 사업 ID
     * @param type        이벤트 유형 (SCHEDULE_CHANGED, STATUS_CHANGED, …)
     * @param summary     한 줄 요약
     * @param before      변경 전 상태 (null 허용, JSON 직렬화됨)
     * @param after       변경 후 상태 (null 허용, JSON 직렬화됨)
     * @param reason      변경 사유 (null 허용 — 필수 여부는 호출자가 사전 검증)
     * @param refType     참조 엔티티 유형 (TASK, MILESTONE, …)
     * @param refEntityId 참조 엔티티 ID
     */
    public TimelineEvent record(Long projectId, String type, String summary,
                       Object before, Object after,
                       String reason, String refType, Long refEntityId) {
        return record(projectId, type, summary, before, after, reason, refType, refEntityId, IMPORTANCE_NORMAL);
    }

    /**
     * 중요도를 지정해 기록한다 (slice-collab-work §A).
     * 0 = 잦은 진행 기록(업무 카드 정방향 이동), 1 = 일반 변경(기본), 2 = 주요 사건(착수·결정·주간 업데이트).
     * 사업 홈 최근 동향은 1 이상, 타임라인 "주요만"은 2만 보여 준다.
     */
    public TimelineEvent record(Long projectId, String type, String summary,
                       Object before, Object after,
                       String reason, String refType, Long refEntityId, int importance) {
        return save(projectId, type, summary, before, after, reason, refType, refEntityId, "MANUAL", currentUser(), importance);
    }

    /**
     * 시스템이 자동으로 만든 변경(e-HR 동기화 등) 기록. {@code source = AUTO}.
     * 자동 변경도 사유를 반드시 넘긴다 (예: "e-HR 재직상태 변경: ACTIVE → RETIRED").
     * 작성자는 항상 {@code system}이다. 관리자가 수동으로 실행해도 그 관리자가 변경한 것처럼 남기지 않는다.
     */
    public TimelineEvent recordAuto(Long projectId, String type, String summary,
                           Object before, Object after,
                           String reason, String refType, Long refEntityId) {
        Objects.requireNonNull(reason, "자동 기록도 사유가 필요합니다");
        return save(projectId, type, summary, before, after, reason, refType, refEntityId, "AUTO", SYSTEM_AUTHOR,
            IMPORTANCE_NORMAL);
    }

    /**
     * 요청 사용자가 아닌 행위자의 자동 기록 (예: OnlyOffice 저장 콜백의 편집자, logging-review.md L-F).
     * {@code source = AUTO}. 콜백처럼 트랜잭션 밖에서 불려도 되게 자체 트랜잭션을 연다.
     */
    @org.springframework.transaction.annotation.Transactional
    public TimelineEvent recordBy(Long projectId, String type, String summary, String reason,
                                  String refType, Long refEntityId, String author, int importance) {
        String a = author == null || author.isBlank() ? SYSTEM_AUTHOR : author;
        return save(projectId, type, summary, null, null, reason, refType, refEntityId, "AUTO",
            a.length() > 200 ? a.substring(0, 200) : a, importance);
    }

    /**
     * 연동 API로 들어온 기록 (slice-integration.md §D, 결정 I-7). {@code source = AUTO}, 중요도 1,
     * 작성자 = 요청 사용자, 날짜 = 외부 시스템의 발생일, 외부 ID로 재전송을 막는다.
     */
    public TimelineEvent recordIntegration(Long projectId, String type, String summary, String reason,
                                           LocalDate eventDate, String refType, Long refEntityId, String externalRef) {
        TimelineEvent event = new TimelineEvent();
        event.setProject(projectRepo.getReferenceById(projectId));
        event.setEventDate(eventDate == null ? LocalDate.now(clock) : eventDate);
        event.setType(type);
        event.setSummary(summary);
        event.setReason(reason);
        event.setRefType(refType);
        event.setRefEntityId(refEntityId);
        event.setSource("AUTO");
        event.setAuthor(currentUser());
        event.setImportance(IMPORTANCE_NORMAL);
        event.setExternalRef(externalRef);
        return eventRepo.saveAndFlush(event);
    }

    /** @return 저장한 이벤트, 바뀐 것이 없어 생략했으면 null */
    private TimelineEvent save(Long projectId, String type, String summary,
                      Object before, Object after,
                      String reason, String refType, Long refEntityId, String source, String author,
                      int importance) {
        String beforeJson = toJson(before);
        String afterJson  = toJson(after);

        // 상태를 남기는 이벤트에서 전·후가 같으면 바뀐 것이 없다. (둘 다 없으면 사건 기록이므로 남긴다)
        if ((beforeJson != null || afterJson != null) && Objects.equals(beforeJson, afterJson)) {
            log.debug("HistoryRecorder: before == after, 이벤트 생략 (type={})", type);
            return null;
        }

        TimelineEvent event = new TimelineEvent();
        event.setProject(projectRepo.getReferenceById(projectId));
        event.setEventDate(LocalDate.now(clock));
        event.setType(type);
        event.setSummary(summary);
        event.setBeforeState(beforeJson);
        event.setAfterState(afterJson);
        event.setReason(reason);
        event.setRefType(refType);
        event.setRefEntityId(refEntityId);
        event.setSource(source);
        event.setAuthor(author);
        event.setImportance(importance);
        return eventRepo.save(event);
    }

    // -------------------------------------------------------------------------

    private String toJson(Object obj) {
        if (obj == null) return null;
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            throw new IllegalStateException("HistoryRecorder: JSON 직렬화 실패", e);
        }
    }

    private String currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated()
                && !"anonymousUser".equals(auth.getPrincipal())) {
            return auth.getName();
        }
        return "system";
    }
}
