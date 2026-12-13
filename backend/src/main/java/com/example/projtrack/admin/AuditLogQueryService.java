package com.example.projtrack.admin;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.audit.AuditLogRepository;
import com.example.projtrack.auth.audit.AuditRecorder;
import com.example.projtrack.auth.policy.UserContext;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 감사 로그 조회 (SYS_ADMIN 전용, slice-admin.md §D, 결정 A-4).
 * 사업 내용은 보여 주지 않는다(ID·이름만). 조회 자체도 감사 로그 {@code AUDIT_VIEWED}로 남긴다 (같은 사람 10분 1건).
 */
@Service
@RequiredArgsConstructor
public class AuditLogQueryService {

    static final int MAX_DAYS = 366;
    static final int MAX_SIZE = 200;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final ProjectAccessChecker accessChecker;
    private final NamedParameterJdbcTemplate jdbc;
    private final AuditLogRepository auditRepo;
    private final AuditRecorder auditRecorder;
    private final Clock clock;

    /**
     * @param from    시작일 (포함, 필수)
     * @param to      종료일 (포함, 필수). 기간은 1년 이내
     * @param actor   행위자 계정·이름 검색 (부분 일치)
     * @param action  행위 코드 (정확히)
     * @param projectId 사업 ID
     */
    @Transactional
    public AuditLogPage search(LocalDate from, LocalDate to, String actor, String action, Long projectId,
                               int page, int size) {
        UserContext admin = accessChecker.checkAdmin();
        if (from == null || to == null) throw new IllegalArgumentException("기간(from, to)을 입력하세요.");
        if (to.isBefore(from)) throw new IllegalArgumentException("종료일이 시작일보다 앞섭니다.");
        if (from.plusDays(MAX_DAYS).isBefore(to)) throw new IllegalArgumentException("기간은 1년 이내로 조회하세요.");
        if (page < 0) throw new IllegalArgumentException("page는 0 이상입니다.");
        int sz = size <= 0 ? 50 : Math.min(size, MAX_SIZE);

        List<String> where = new ArrayList<>();
        var params = new MapSqlParameterSource()
            .addValue("from", from.atStartOfDay(SEOUL).toOffsetDateTime())
            .addValue("to", to.plusDays(1).atStartOfDay(SEOUL).toOffsetDateTime());
        where.add("a.occurred_at >= :from AND a.occurred_at < :to");
        if (actor != null && !actor.isBlank()) {
            where.add("(lower(a.actor_username) LIKE :actor ESCAPE '\\' OR lower(coalesce(u.display_name, '')) LIKE :actor ESCAPE '\\')");
            params.addValue("actor", "%" + escapeLike(actor.strip().toLowerCase()) + "%");
        }
        if (action != null && !action.isBlank()) {
            where.add("a.action = :action");
            params.addValue("action", action.strip());
        }
        if (projectId != null) {
            where.add("a.project_id = :projectId");
            params.addValue("projectId", projectId);
        }
        String from_ = " FROM audit_log a LEFT JOIN app_user u ON u.user_id = a.actor_user_id"
            + " LEFT JOIN project p ON p.project_id = a.project_id WHERE " + String.join(" AND ", where);

        Long total = jdbc.queryForObject("SELECT count(*)" + from_, params, Long.class);
        params.addValue("limit", sz).addValue("offset", (long) page * sz);
        List<AuditLogPage.AuditLogRow> rows = jdbc.query(
            "SELECT a.audit_id, a.occurred_at, a.actor_user_id, a.actor_username, u.display_name, a.action,"
                + " a.project_id, p.name AS project_name, a.basis, a.target, a.detail::text AS detail" + from_
                + " ORDER BY a.occurred_at DESC, a.audit_id DESC LIMIT :limit OFFSET :offset",
            params, (rs, i) -> new AuditLogPage.AuditLogRow(
                rs.getLong("audit_id"),
                rs.getObject("occurred_at", OffsetDateTime.class),
                (Long) rs.getObject("actor_user_id"),
                rs.getString("actor_username"),
                rs.getString("display_name"),
                rs.getString("action"),
                (Long) rs.getObject("project_id"),
                rs.getString("project_name"),
                rs.getString("basis"),
                rs.getString("target"),
                rs.getString("detail")));

        recordView(admin, from, to, actor, action, projectId);
        return new AuditLogPage(rows, total == null ? 0 : total, page, sz);
    }

    /** 감사 로그를 본 것도 남긴다. 페이지를 넘기며 보는 것까지 매번 남기지 않게 같은 사람 10분 1건 */
    private void recordView(UserContext admin, LocalDate from, LocalDate to, String actor, String action, Long projectId) {
        OffsetDateTime since = OffsetDateTime.now(clock).minusMinutes(10);
        if (auditRepo.existsByActorUserIdAndActionAndOccurredAtAfter(admin.userId(), "AUDIT_VIEWED", since)) return;
        Map<String, Object> detail = new java.util.LinkedHashMap<>();
        detail.put("from", from.toString());
        detail.put("to", to.toString());
        if (actor != null && !actor.isBlank()) detail.put("actor", actor);
        if (action != null && !action.isBlank()) detail.put("action", action);
        if (projectId != null) detail.put("projectId", projectId);
        auditRecorder.event(admin.userId(), admin.username(), "AUDIT_VIEWED", null, detail);
    }

    private static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
