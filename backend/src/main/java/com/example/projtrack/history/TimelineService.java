package com.example.projtrack.history;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.history.dto.TimelineDtos;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.LocalDate;
import java.util.*;

/**
 * 히스토리 타임라인 전체 조회 (design 4.3, slice-collab-work §F).
 * 최신순, 쪽 단위(기본 50건, 최대 200건). 필터: 기간, 유형 여러 개, 키워드(요약·사유), 주요(중요도 2)만.
 * 예산 이벤트(집행 항목·협약·비목)의 전·후 상태에 든 금액은 예산 금액 권한이 없으면 지운다 (slice-budget.md 결정 B-7).
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class TimelineService {

    static final int DEFAULT_SIZE = 50;
    static final int MAX_SIZE = 200;

    private final NamedParameterJdbcTemplate jdbc;
    private final ProjectAccessChecker accessChecker;
    private final ObjectMapper objectMapper;

    /** 예산 이벤트(집행 항목·협약·비목) 전·후 상태에서 금액 권한이 없으면 지우는 키 */
    static final Set<String> AMOUNT_KEYS = Set.of("plannedAmount", "actualAmount", "govAmount", "companyAmount", "budget");
    /** 금액이 든 전·후 상태를 남기는 참조 유형 */
    static final Set<String> AMOUNT_REF_TYPES = Set.of("PAYMENT", "GRANT", "BUDGET_LINE", "WA_TXN");

    public TimelineDtos.Page list(Long projectId, LocalDate from, LocalDate to, Collection<String> types,
                                  String q, boolean majorOnly, int page, Integer size) {
        return list(projectId, from, to, types, q, majorOnly, page, size, true);
    }

    /** 연동 API용: 금액 권한과 상관없이 전·후 상태의 금액을 지운다 (결정 I-5) */
    public TimelineDtos.Page listWithoutAmounts(Long projectId, LocalDate from, LocalDate to, Collection<String> types,
                                                String q, boolean majorOnly, int page, Integer size) {
        return list(projectId, from, to, types, q, majorOnly, page, size, false);
    }

    private TimelineDtos.Page list(Long projectId, LocalDate from, LocalDate to, Collection<String> types,
                                   String q, boolean majorOnly, int page, Integer size, boolean allowAmount) {
        accessChecker.checkRead(projectId);
        int pageSize = size == null ? DEFAULT_SIZE : Math.clamp(size, 1, MAX_SIZE);
        int pageNo = Math.max(page, 0);
        if (from != null && to != null && to.isBefore(from)) {
            throw new IllegalArgumentException("기간의 끝이 시작보다 앞설 수 없습니다.");
        }

        StringBuilder where = new StringBuilder(" WHERE project_id = :pid");
        MapSqlParameterSource params = new MapSqlParameterSource("pid", projectId);
        if (from != null) { where.append(" AND event_date >= :from"); params.addValue("from", from); }
        if (to != null) { where.append(" AND event_date <= :to"); params.addValue("to", to); }
        List<String> typeList = types == null ? List.of()
            : types.stream().filter(t -> t != null && !t.isBlank()).map(String::strip).toList();
        if (!typeList.isEmpty()) { where.append(" AND type IN (:types)"); params.addValue("types", typeList); }
        if (majorOnly) { where.append(" AND importance >= 2"); }
        if (q != null && !q.isBlank()) {
            where.append(" AND (summary ILIKE :q ESCAPE '\\' OR coalesce(reason, '') ILIKE :q ESCAPE '\\')");
            params.addValue("q", "%" + escapeLike(q.strip()) + "%");
        }

        Long total = jdbc.queryForObject("SELECT count(*) FROM timeline_event" + where, params, Long.class);
        params.addValue("limit", pageSize).addValue("offset", (long) pageNo * pageSize);
        List<Row> rows = jdbc.query(
            "SELECT event_id, event_date, type, summary, author, source, importance, reason,"
                + " before_state::text AS before_state, after_state::text AS after_state, ref_type, ref_entity_id"
                + " FROM timeline_event" + where
                + " ORDER BY event_date DESC, event_id DESC LIMIT :limit OFFSET :offset",
            params,
            (rs, i) -> new Row(rs.getLong("event_id"), rs.getObject("event_date", LocalDate.class),
                rs.getString("type"), rs.getString("summary"), rs.getString("author"), rs.getString("source"),
                rs.getInt("importance"), rs.getString("reason"), rs.getString("before_state"),
                rs.getString("after_state"), rs.getString("ref_type"),
                (Long) rs.getObject("ref_entity_id", Long.class)));

        boolean amount = allowAmount && accessChecker.canViewBudgetAmount(projectId);
        Map<String, List<TimelineDtos.Doc>> docs = documents(rows);
        List<TimelineDtos.Item> items = rows.stream().map(r -> {
            List<TimelineDtos.Doc> d = new ArrayList<>(docs.getOrDefault("EVENT:" + r.eventId(), List.of()));
            if (r.refEntityId() != null && REF_DOC_TYPES.contains(r.refType())) {
                d.addAll(docs.getOrDefault(r.refType() + ":" + r.refEntityId(), List.of()));
            }
            return new TimelineDtos.Item(r.eventId(), r.eventDate(), r.type(), r.summary(), r.author(), r.source(),
                r.importance(), r.reason(), scrub(r.beforeState(), r.refType(), amount),
                scrub(r.afterState(), r.refType(), amount), r.refType(), r.refEntityId(),
                d.stream().distinct().toList());
        }).toList();
        return new TimelineDtos.Page(items, total == null ? 0 : total, pageNo, pageSize);
    }

    /** 이벤트가 가리키는 대상의 첨부도 함께 보여 주는 참조 유형 */
    private static final Set<String> REF_DOC_TYPES = Set.of("DECISION", "ISSUE", "PAYMENT");

    /** 예산 이벤트이고 금액 권한이 없으면 전·후 상태 JSON에서 금액 키를 지운다 */
    String scrub(String json, String refType, boolean canViewAmount) {
        if (json == null || canViewAmount || !AMOUNT_REF_TYPES.contains(refType)) {
            return json;
        }
        JsonNode node = objectMapper.readTree(json);
        if (node instanceof ObjectNode obj) {
            AMOUNT_KEYS.forEach(obj::remove);
            return objectMapper.writeValueAsString(obj);
        }
        return json;
    }

    /** 이벤트 직접 연결 문서와 결정·이슈·집행 항목 첨부를 한 번에 조회. 키 = "참조유형:ID" */
    private Map<String, List<TimelineDtos.Doc>> documents(List<Row> rows) {
        if (rows.isEmpty()) return Map.of();
        List<Long> eventIds = rows.stream().map(Row::eventId).toList();
        List<Long> decisionIds = rows.stream().filter(r -> "DECISION".equals(r.refType()) && r.refEntityId() != null)
            .map(Row::refEntityId).distinct().toList();
        List<Long> issueIds = rows.stream().filter(r -> "ISSUE".equals(r.refType()) && r.refEntityId() != null)
            .map(Row::refEntityId).distinct().toList();
        List<Long> paymentIds = rows.stream().filter(r -> "PAYMENT".equals(r.refType()) && r.refEntityId() != null)
            .map(Row::refEntityId).distinct().toList();
        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("events", eventIds)
            .addValue("decisions", decisionIds.isEmpty() ? List.of(-1L) : decisionIds)
            .addValue("issues", issueIds.isEmpty() ? List.of(-1L) : issueIds)
            .addValue("payments", paymentIds.isEmpty() ? List.of(-1L) : paymentIds);
        Map<String, List<TimelineDtos.Doc>> result = new HashMap<>();
        jdbc.query(
            "SELECT r.ref_type, r.ref_entity_id, l.document_id, l.title, l.source, l.original_url"
                + " FROM document_ref r JOIN document_link l ON l.document_id = r.document_id"
                + " WHERE (r.ref_type = 'EVENT' AND r.ref_entity_id IN (:events))"
                + "    OR (r.ref_type = 'DECISION' AND r.ref_entity_id IN (:decisions))"
                + "    OR (r.ref_type = 'ISSUE' AND r.ref_entity_id IN (:issues))"
                + "    OR (r.ref_type = 'PAYMENT' AND r.ref_entity_id IN (:payments))"
                + " ORDER BY l.document_id",
            params,
            rs -> {
                result.computeIfAbsent(rs.getString("ref_type") + ":" + rs.getLong("ref_entity_id"), k -> new ArrayList<>())
                    .add(new TimelineDtos.Doc(rs.getLong("document_id"), rs.getString("title"),
                        rs.getString("source"), rs.getString("original_url")));
            });
        return result;
    }

    private static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private record Row(Long eventId, LocalDate eventDate, String type, String summary, String author, String source,
                       int importance, String reason, String beforeState, String afterState,
                       String refType, Long refEntityId) {}
}
