package com.example.projtrack.wa.draft;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** {@code wa_evidence_draft}·{@code wa_draft_txn} 읽기·쓰기 (JDBC, WA-c1) */
@Component
@RequiredArgsConstructor
public class WaDraftStore {

    private final JdbcClient jdbc;

    public record Draft(Long draftId, Long projectId, String status, Long drafterUserId, String drafterName,
                        String drafterEmpNo, String originId, String bodyHtml, String bodySha256, String templateName,
                        int txnCount, String waDraftNo, String sentVia, OffsetDateTime createdAt, OffsetDateTime draftedAt,
                        OffsetDateTime decidedAt, String decidedBy, String decidedReason) {}

    /** 기안에 넣은 거래 요약 (금액 없음) */
    public record DraftTxn(Long draftId, Long txnId, LocalDate usedOn, String merchant, String last4) {}

    private static final String COLS = """
        d.draft_id, d.project_id, d.status, d.drafter_user_id, u.display_name AS drafter_name, d.drafter_emp_no, d.origin_id,
        d.body_html, d.body_sha256, d.template_name, d.txn_count, d.wa_draft_no, d.sent_via, d.created_at, d.drafted_at,
        d.decided_at, d.decided_by, d.decided_reason
        """;
    private static final String FROM = " FROM wa_evidence_draft d JOIN app_user u ON u.user_id = d.drafter_user_id ";

    public Long insert(Long projectId, Long drafterUserId, String empNo, String originId, String html, String sha,
                       String templateName, List<Long> txnIds, String by) {
        Long id = jdbc.sql("""
                INSERT INTO wa_evidence_draft (project_id, status, drafter_user_id, drafter_emp_no, origin_id, body_html, body_sha256,
                    template_name, txn_count, created_by, updated_by)
                VALUES (?, 'PENDING', ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING draft_id
                """)
            .params(projectId, drafterUserId, empNo, originId, html, sha, templateName, txnIds.size(), by, by)
            .query(Long.class).single();
        for (int k = 0; k < txnIds.size(); k++) {
            jdbc.sql("INSERT INTO wa_draft_txn (draft_id, wa_txn_id, sort_order, created_by, updated_by) VALUES (?, ?, ?, ?, ?)")
                .params(id, txnIds.get(k), k, by, by).update();
        }
        return id;
    }

    public Optional<Draft> find(Long projectId, Long draftId) {
        return jdbc.sql("SELECT " + COLS + FROM + "WHERE d.draft_id = ? AND d.project_id = ?")
            .params(draftId, projectId).query(WaDraftStore::map).optional();
    }

    /** 상태 변경 전 잠금 */
    public Optional<Draft> lock(Long projectId, Long draftId) {
        jdbc.sql("SELECT draft_id FROM wa_evidence_draft WHERE draft_id = ? AND project_id = ? FOR UPDATE")
            .params(draftId, projectId).query(Long.class).optional();
        return find(projectId, draftId);
    }

    public List<Draft> byProject(Long projectId, int limit) {
        return jdbc.sql("SELECT " + COLS + FROM + "WHERE d.project_id = ? ORDER BY d.draft_id DESC LIMIT ?")
            .params(projectId, limit).query(WaDraftStore::map).list();
    }

    public List<Long> txnIds(Long draftId) {
        return jdbc.sql("SELECT wa_txn_id FROM wa_draft_txn WHERE draft_id = ? ORDER BY sort_order")
            .param(draftId).query(Long.class).list();
    }

    public Map<Long, List<DraftTxn>> txns(Collection<Long> draftIds) {
        Map<Long, List<DraftTxn>> m = new HashMap<>();
        if (draftIds.isEmpty()) return m;
        jdbc.sql("""
                SELECT x.draft_id, t.wa_txn_id, t.used_on, t.merchant, t.last4
                  FROM wa_draft_txn x JOIN wa_transaction t ON t.wa_txn_id = x.wa_txn_id
                 WHERE x.draft_id IN (:ids) ORDER BY x.draft_id, x.sort_order
                """)
            .param("ids", List.copyOf(draftIds))
            .query((rs, i) -> new DraftTxn(rs.getLong("draft_id"), rs.getLong("wa_txn_id"),
                rs.getObject("used_on", LocalDate.class), rs.getString("merchant"), rs.getString("last4")))
            .list()
            .forEach(t -> m.computeIfAbsent(t.draftId(), k -> new java.util.ArrayList<>()).add(t));
        return m;
    }

    /** 거래에 걸린 기안의 상태 */
    public Map<Long, String> statuses(Collection<Long> draftIds) {
        Map<Long, String> m = new HashMap<>();
        if (draftIds.isEmpty()) return m;
        jdbc.sql("SELECT draft_id, status FROM wa_evidence_draft WHERE draft_id IN (:ids)")
            .param("ids", List.copyOf(draftIds))
            .query((rs, i) -> Map.entry(rs.getLong(1), rs.getString(2))).list()
            .forEach(e -> m.put(e.getKey(), e.getValue()));
        return m;
    }

    public void markDrafted(Long draftId, String via, String docNo, String by) {
        jdbc.sql("""
                UPDATE wa_evidence_draft SET status = 'DRAFTED', sent_via = ?, wa_draft_no = ?, drafted_at = now(),
                    updated_by = ?, updated_at = now() WHERE draft_id = ?
                """)
            .params(via, docNo, by, draftId).update();
    }

    public void setDocNo(Long draftId, String docNo, String by) {
        jdbc.sql("UPDATE wa_evidence_draft SET wa_draft_no = ?, updated_by = ?, updated_at = now() WHERE draft_id = ?")
            .params(docNo, by, draftId).update();
    }

    public void decide(Long draftId, String status, String reason, String by) {
        jdbc.sql("""
                UPDATE wa_evidence_draft SET status = ?, decided_at = now(), decided_by = ?, decided_reason = ?,
                    updated_by = ?, updated_at = now() WHERE draft_id = ?
                """)
            .params(status, by, reason, by, draftId).update();
    }

    public boolean docNoTaken(String docNo, Long exceptDraftId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM wa_evidence_draft WHERE wa_draft_no = ? AND draft_id <> ?)")
            .params(docNo, exceptDraftId).query(Boolean.class).single();
    }

    private static Draft map(ResultSet rs, int i) throws SQLException {
        return new Draft(rs.getLong("draft_id"), rs.getLong("project_id"), rs.getString("status"), rs.getLong("drafter_user_id"),
            rs.getString("drafter_name"), rs.getString("drafter_emp_no"), rs.getString("origin_id"), rs.getString("body_html"),
            rs.getString("body_sha256"), rs.getString("template_name"), rs.getInt("txn_count"), rs.getString("wa_draft_no"),
            rs.getString("sent_via"), rs.getObject("created_at", OffsetDateTime.class),
            rs.getObject("drafted_at", OffsetDateTime.class), rs.getObject("decided_at", OffsetDateTime.class),
            rs.getString("decided_by"), rs.getString("decided_reason"));
    }
}
