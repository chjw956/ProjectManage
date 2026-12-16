package com.example.projtrack.auth.audit;

import com.example.projtrack.integration.IntegrationAuthFilter;
import java.util.LinkedHashMap;
import java.util.Map;
import com.example.projtrack.auth.policy.AccessBasis;
import com.example.projtrack.auth.policy.UserContext;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.OffsetDateTime;

/**
 * 감사 로그 기록 (docs/plans/slice-collab-base.md §C).
 *
 * <ul>
 *   <li>별도 트랜잭션(REQUIRES_NEW): 조회 트랜잭션 안에서도 기록되고, 본 작업이 롤백돼도 접근 사실은 남는다</li>
 *   <li>조회(READ)는 같은 사용자·사업 기준 10분에 1건만 (S1-1). 쓰기·관리·권한 관련은 매번</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class AuditRecorder {

    static final int READ_DEDUP_MINUTES = 10;

    private final AuditLogRepository repo;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /** 참여자가 아닌 사람(PMO·열람 권한)의 사업 접근 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void access(UserContext user, Long projectId, String action, AccessBasis basis) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        if ("READ".equals(action) && repo.existsByActorUserIdAndProjectIdAndActionAndOccurredAtAfter(
                user.userId(), projectId, "READ", now.minusMinutes(READ_DEDUP_MINUTES))) {
            return;
        }
        save(now, user.userId(), user.username(), action, projectId, basis.name(), currentRequest(), null);
    }

    /**
     * 파일 내려받기 (logging-review.md L-F, 결정 L-6). 비참여자(PMO·열람 권한)와 기밀 사업만, 매번 남긴다.
     * 경로는 남기지 않고 파일 이름만 detail에 둔다.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void download(UserContext user, Long projectId, AccessBasis basis, String fileName) {
        save(OffsetDateTime.now(clock), user.userId(), user.username(), "DOWNLOAD", projectId, basis.name(),
            currentRequest(), java.util.Map.of("file", fileName == null ? "" : fileName));
    }

    /**
     * 권한 거부 시도 (logging-review.md L-3). 같은 계정·사업(사업 없으면 같은 계정·기능)은 10분에 1건.
     * 등록되지 않은 계정도 계정 이름으로 남긴다 (actorUserId null).
     *
     * @param required 필요했던 권한 (예: "READ", "PMO", "SYS_ADMIN", "ACTIVE_USER")
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void denied(Long actorUserId, String actorUsername, Long projectId, String required) {
        if (actorUsername == null) return;
        OffsetDateTime now = OffsetDateTime.now(clock);
        OffsetDateTime since = now.minusMinutes(READ_DEDUP_MINUTES);
        boolean recent = projectId == null
            ? repo.existsByActorUsernameAndProjectIdIsNullAndActionAndOccurredAtAfter(actorUsername, "DENIED", since)
            : repo.existsByActorUsernameAndProjectIdAndActionAndOccurredAtAfter(actorUsername, projectId, "DENIED", since);
        if (recent) return;
        save(now, actorUserId, actorUsername, "DENIED", projectId, null, currentRequest(),
            java.util.Map.of("required", required));
    }

    /** 권한 요청·승인·역할 변경 등 사건 기록 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void event(Long actorUserId, String actorUsername, String action, Long projectId, Object detail) {
        save(OffsetDateTime.now(clock), actorUserId, actorUsername, action, projectId, null, currentRequest(), detail);
    }

    private void save(OffsetDateTime now, Long actorId, String actorName, String action, Long projectId,
                      String basis, String target, Object detail) {
        AuditLog log = new AuditLog();
        log.setOccurredAt(now);
        log.setActorUserId(actorId);
        log.setActorUsername(actorName);
        log.setAction(action);
        log.setProjectId(projectId);
        log.setBasis(basis);
        log.setTarget(target);
        log.setDetail(withVia(detail));
        repo.save(log);
    }

    /** 요청 속성: 감사 로그 detail.via (연동 API 밖에서 어느 기능을 거쳤는지, 예: {@code DOCQA}) */
    public static final String VIA_ATTR = "projtrack.audit.via";

    /**
     * 지금 요청이 어느 기능을 거쳤는지 표시한다. 이후 이 요청에서 남기는 감사 로그 detail에 {@code via}가 붙는다.
     * 요청 밖(스케줄러 등)에서는 아무것도 하지 않는다.
     */
    public static void markVia(String via) {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            attrs.getRequest().setAttribute(VIA_ATTR, via);
        }
    }

    /**
     * 연동 API를 거친 요청이면 detail에 {@code via: 클라이언트 ID}를, {@link #markVia}로 표시한 요청이면 그 값을 붙인다
     * (slice-integration.md §A, slice-evidence-qa.md §D). detail이 JSON 객체가 아니면 {@code {via, detail}}로 감싼다.
     */
    private String withVia(Object detail) {
        String via = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            if (attrs.getRequest().getAttribute(IntegrationAuthFilter.CLIENT_ATTR) instanceof String id) via = id;
            else if (attrs.getRequest().getAttribute(VIA_ATTR) instanceof String v) via = v;
        }
        if (via == null) return detail == null ? null : objectMapper.writeValueAsString(detail);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("via", via);
        if (detail != null) {
            Object tree = objectMapper.convertValue(detail, Object.class);
            if (tree instanceof Map<?, ?> m) m.forEach((k, v) -> out.put(String.valueOf(k), v));
            else out.put("detail", tree);
        }
        return objectMapper.writeValueAsString(out);
    }

    /** "GET /api/v1/projects/3" 형태. 요청 밖(배치)이면 null */
    private static String currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletRequest req = attrs.getRequest();
            String target = req.getMethod() + " " + req.getRequestURI();
            return target.length() > 300 ? target.substring(0, 300) : target;
        }
        return null;
    }
}
