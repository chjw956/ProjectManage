package com.example.projtrack.wa.txn;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * {@code wa_transaction} 읽기·쓰기 (JDBC).
 * 수집은 거래 키로 한 번만 저장하고 WA 값이 바뀌면 고친다. 매칭 값(사업·비목·적요·세목·집행 항목)은 수집이 건드리지 않는다.
 */
@Component
@RequiredArgsConstructor
public class WaTxnStore {

    private final JdbcClient jdbc;

    /** WA에서 받은 값 (수집이 쓰는 부분) */
    public record Wa(String waKey, String last4, String holderEmpNo, String holderName, LocalDate usedOn, String merchant,
                     BigDecimal amount, BigDecimal vatAmount, String waStatus, String waDocNo, String accountCode,
                     String accountName, String sapSummary) {

        boolean sameAs(Wa o) {
            return Objects.equals(waStatus, o.waStatus) && Objects.equals(waDocNo, o.waDocNo)
                && Objects.equals(merchant, o.merchant) && amount.compareTo(o.amount) == 0
                && sameAmount(vatAmount, o.vatAmount) && Objects.equals(usedOn, o.usedOn)
                && Objects.equals(holderEmpNo, o.holderEmpNo) && Objects.equals(holderName, o.holderName)
                && Objects.equals(accountCode, o.accountCode) && Objects.equals(accountName, o.accountName)
                && Objects.equals(sapSummary, o.sapSummary);
        }
    }

    /** 저장된 거래 한 건 (WA 값 + 매칭 값) */
    public record Row(Long txnId, Wa wa, OffsetDateTime syncedAt, Long projectId, Long budgetLineId, String summary,
                      String subItem, Long paymentId, Long draftId) {

        public boolean matched() {
            return projectId != null;
        }
    }

    public enum Upsert { CREATED, UPDATED, UNCHANGED }

    public record UpsertResult(Upsert kind, Long txnId) {}

    /** 매칭된 거래 중 예정액 계산에 쓰는 값 */
    public record PendingRow(Long budgetLineId, String waStatus, boolean hasPayment, BigDecimal amount) {}

    private static final String COLS = """
        wa_txn_id, wa_key, last4, holder_emp_no, holder_name, used_on, merchant, amount, vat_amount, wa_status, wa_doc_no,
        account_code, account_name, sap_summary, synced_at, project_id, budget_line_id, summary, sub_item, payment_id, draft_id
        """;

    public UpsertResult upsert(Wa r, OffsetDateTime now) {
        Optional<Row> existing = jdbc.sql("SELECT " + COLS + " FROM wa_transaction WHERE wa_key = ?")
            .param(r.waKey()).query(WaTxnStore::map).optional();
        if (existing.isEmpty()) {
            Long id = jdbc.sql("""
                    INSERT INTO wa_transaction (wa_key, last4, holder_emp_no, holder_name, used_on, merchant, amount, vat_amount,
                        wa_status, wa_doc_no, account_code, account_name, sap_summary, synced_at, created_by, updated_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'system', 'system')
                    RETURNING wa_txn_id
                    """)
                .params(r.waKey(), r.last4(), r.holderEmpNo(), r.holderName(), r.usedOn(), r.merchant(), r.amount(),
                    r.vatAmount(), r.waStatus(), r.waDocNo(), r.accountCode(), r.accountName(), r.sapSummary(), now)
                .query(Long.class).single();
            return new UpsertResult(Upsert.CREATED, id);
        }
        Long id = existing.get().txnId();
        boolean changed = !existing.get().wa().sameAs(r);
        if (changed) {
            jdbc.sql("""
                    UPDATE wa_transaction SET holder_emp_no = ?, holder_name = ?, used_on = ?, merchant = ?, amount = ?,
                        vat_amount = ?, wa_status = ?, wa_doc_no = ?, account_code = ?, account_name = ?, sap_summary = ?,
                        synced_at = ?, updated_by = 'system', updated_at = now()
                     WHERE wa_txn_id = ?
                    """)
                .params(r.holderEmpNo(), r.holderName(), r.usedOn(), r.merchant(), r.amount(), r.vatAmount(), r.waStatus(),
                    r.waDocNo(), r.accountCode(), r.accountName(), r.sapSummary(), now, id)
                .update();
        } else {
            jdbc.sql("UPDATE wa_transaction SET synced_at = ? WHERE wa_txn_id = ?").params(now, id).update();
        }
        return new UpsertResult(changed ? Upsert.UPDATED : Upsert.UNCHANGED, id);
    }

    /** 뒤 4자리 묶음의 거래 (최신순) */
    public List<Row> byLast4(Collection<String> last4s, int limit) {
        if (last4s.isEmpty()) return List.of();
        return jdbc.sql("SELECT " + COLS + " FROM wa_transaction WHERE last4 IN (:l) ORDER BY used_on DESC, wa_txn_id DESC LIMIT :n")
            .param("l", List.copyOf(last4s)).param("n", limit)
            .query(WaTxnStore::map).list();
    }

    /** 이 사업에 매칭된 거래 (최신순) */
    public List<Row> byProject(Long projectId, int limit) {
        return jdbc.sql("SELECT " + COLS + " FROM wa_transaction WHERE project_id = ? ORDER BY used_on DESC, wa_txn_id DESC LIMIT ?")
            .params(projectId, limit).query(WaTxnStore::map).list();
    }

    public Optional<Row> find(Long txnId) {
        return jdbc.sql("SELECT " + COLS + " FROM wa_transaction WHERE wa_txn_id = ?").param(txnId).query(WaTxnStore::map).optional();
    }

    /** 매칭·집행 항목 처리 전 행 잠금 (동시 매칭·수집 경쟁 방지) */
    public Optional<Row> lock(Long txnId) {
        return jdbc.sql("SELECT " + COLS + " FROM wa_transaction WHERE wa_txn_id = ? FOR UPDATE").param(txnId)
            .query(WaTxnStore::map).optional();
    }

    public void saveMatch(Long txnId, Long projectId, Long budgetLineId, String summary, String subItem, String by,
                          boolean firstMatch) {
        jdbc.sql("""
                UPDATE wa_transaction SET project_id = ?, budget_line_id = ?, summary = ?, sub_item = ?,
                    matched_by = CASE WHEN ? THEN ? ELSE matched_by END,
                    matched_at = CASE WHEN ? THEN now() ELSE matched_at END,
                    updated_by = ?, updated_at = now()
                 WHERE wa_txn_id = ?
                """)
            .params(projectId, budgetLineId, summary, subItem, firstMatch, by, firstMatch, by, txnId)
            .update();
    }

    /** 매칭 해제. 적요·세목은 남긴다 (다시 매칭할 때 쓰도록) */
    public void clearMatch(Long txnId, String by) {
        jdbc.sql("""
                UPDATE wa_transaction SET project_id = NULL, budget_line_id = NULL, payment_id = NULL,
                    matched_by = NULL, matched_at = NULL, updated_by = ?, updated_at = now()
                 WHERE wa_txn_id = ?
                """)
            .params(by, txnId).update();
    }

    /** 기안 잠금: 거래 행을 ID 순으로 잠가 읽는다 (동시 기안 차단, §F-2) */
    public List<Row> lockAll(Collection<Long> txnIds) {
        if (txnIds.isEmpty()) return List.of();
        return jdbc.sql("SELECT " + COLS + " FROM wa_transaction WHERE wa_txn_id IN (:ids) ORDER BY wa_txn_id FOR UPDATE")
            .param("ids", List.copyOf(txnIds)).query(WaTxnStore::map).list();
    }

    /** 거래를 기안에 묶거나(draftId) 푼다(null) */
    public void setDraft(Collection<Long> txnIds, Long draftId) {
        if (txnIds.isEmpty()) return;
        jdbc.sql("UPDATE wa_transaction SET draft_id = :d WHERE wa_txn_id IN (:ids)")
            .param("d", draftId).param("ids", List.copyOf(txnIds)).update();
    }

    public void setPayment(Long txnId, Long paymentId) {
        jdbc.sql("UPDATE wa_transaction SET payment_id = ? WHERE wa_txn_id = ?").params(paymentId, txnId).update();
    }

    /** 비목이 바뀐 거래의 집행 항목 비목도 맞춘다 */
    public void syncPaymentLine(Long paymentId, Long budgetLineId) {
        jdbc.sql("UPDATE payment SET budget_line_id = ? WHERE payment_id = ?").params(budgetLineId, paymentId).update();
    }

    /** 예정액 계산용: 이 사업에 매칭된 거래 */
    public List<PendingRow> pendingRows(Long projectId) {
        return jdbc.sql("SELECT budget_line_id, wa_status, payment_id IS NOT NULL AS has_payment, amount FROM wa_transaction WHERE project_id = ?")
            .param(projectId)
            .query((rs, i) -> new PendingRow((Long) rs.getObject("budget_line_id"), rs.getString("wa_status"),
                rs.getBoolean("has_payment"), rs.getBigDecimal("amount")))
            .list();
    }

    /** 이 사업에서 쓴 세목 (많이 쓴 순, 최대 50개, 결정 C-20) */
    public List<String> subItems(Long projectId) {
        return jdbc.sql("""
                SELECT sub_item FROM wa_transaction WHERE project_id = ? AND sub_item IS NOT NULL
                 GROUP BY sub_item ORDER BY count(*) DESC, sub_item LIMIT 50
                """)
            .param(projectId).query(String.class).list();
    }

    private static boolean sameAmount(BigDecimal a, BigDecimal b) {
        return a == null || b == null ? a == b : a.compareTo(b) == 0;
    }

    private static Row map(ResultSet rs, int i) throws SQLException {
        Wa wa = new Wa(rs.getString("wa_key"), rs.getString("last4"), rs.getString("holder_emp_no"), rs.getString("holder_name"),
            rs.getObject("used_on", LocalDate.class), rs.getString("merchant"), rs.getBigDecimal("amount"),
            rs.getBigDecimal("vat_amount"), rs.getString("wa_status"), rs.getString("wa_doc_no"), rs.getString("account_code"),
            rs.getString("account_name"), rs.getString("sap_summary"));
        return new Row(rs.getLong("wa_txn_id"), wa, rs.getObject("synced_at", OffsetDateTime.class),
            (Long) rs.getObject("project_id"), (Long) rs.getObject("budget_line_id"), rs.getString("summary"),
            rs.getString("sub_item"), (Long) rs.getObject("payment_id"), (Long) rs.getObject("draft_id"));
    }
}
