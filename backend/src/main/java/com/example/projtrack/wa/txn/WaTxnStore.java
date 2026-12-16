package com.example.projtrack.wa.txn;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** {@code wa_transaction} 읽기·쓰기 (JDBC). 수집은 거래 키로 한 번만 저장하고 상태·내용이 바뀌면 고친다. */
@Component
@RequiredArgsConstructor
public class WaTxnStore {

    private final JdbcClient jdbc;

    public record Row(Long txnId, String waKey, String last4, String holderEmpNo, String holderName, OffsetDateTime usedAt,
                      String merchant, BigDecimal amount, String waStatus, String waDocNo, OffsetDateTime syncedAt) {

        boolean sameAs(Row o) {
            return Objects.equals(waStatus, o.waStatus) && Objects.equals(waDocNo, o.waDocNo)
                && Objects.equals(merchant, o.merchant) && amount.compareTo(o.amount) == 0
                && sameInstant(usedAt, o.usedAt) && Objects.equals(holderEmpNo, o.holderEmpNo)
                && Objects.equals(holderName, o.holderName);
        }
    }

    /** DB(TIMESTAMPTZ)는 마이크로초로 반올림해 저장한다. 나노초까지 비교하면 그대로인 거래도 바뀐 것으로 센다 */
    static boolean sameInstant(OffsetDateTime a, OffsetDateTime b) {
        return Math.abs(Duration.between(a, b).toNanos()) < 1_000;
    }

    public enum Upsert { CREATED, UPDATED, UNCHANGED }

    private static final String COLS = """
        wa_txn_id, wa_key, last4, holder_emp_no, holder_name, used_at, merchant, amount, wa_status, wa_doc_no, synced_at
        """;

    public Upsert upsert(Row r, OffsetDateTime now) {
        Optional<Row> existing = jdbc.sql("SELECT " + COLS + " FROM wa_transaction WHERE wa_key = ?")
            .param(r.waKey()).query(WaTxnStore::map).optional();
        if (existing.isEmpty()) {
            jdbc.sql("""
                    INSERT INTO wa_transaction (wa_key, last4, holder_emp_no, holder_name, used_at, merchant, amount,
                        wa_status, wa_doc_no, synced_at, created_by, updated_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'system', 'system')
                    """)
                .params(r.waKey(), r.last4(), r.holderEmpNo(), r.holderName(), r.usedAt(), r.merchant(), r.amount(),
                    r.waStatus(), r.waDocNo(), now)
                .update();
            return Upsert.CREATED;
        }
        boolean changed = !existing.get().sameAs(r);
        if (changed) {
            jdbc.sql("""
                    UPDATE wa_transaction SET holder_emp_no = ?, holder_name = ?, used_at = ?, merchant = ?, amount = ?,
                        wa_status = ?, wa_doc_no = ?, synced_at = ?, updated_by = 'system', updated_at = now()
                     WHERE wa_key = ?
                    """)
                .params(r.holderEmpNo(), r.holderName(), r.usedAt(), r.merchant(), r.amount(), r.waStatus(), r.waDocNo(),
                    now, r.waKey())
                .update();
        } else {
            jdbc.sql("UPDATE wa_transaction SET synced_at = ? WHERE wa_key = ?").params(now, r.waKey()).update();
        }
        return changed ? Upsert.UPDATED : Upsert.UNCHANGED;
    }

    /** 뒤 4자리 묶음의 거래 (최신순) */
    public List<Row> byLast4(Collection<String> last4s, int limit) {
        if (last4s.isEmpty()) return List.of();
        return jdbc.sql("SELECT " + COLS + " FROM wa_transaction WHERE last4 IN (:l) ORDER BY used_at DESC, wa_txn_id DESC LIMIT :n")
            .param("l", List.copyOf(last4s)).param("n", limit)
            .query(WaTxnStore::map).list();
    }

    private static Row map(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Row(rs.getLong("wa_txn_id"), rs.getString("wa_key"), rs.getString("last4"), rs.getString("holder_emp_no"),
            rs.getString("holder_name"), rs.getObject("used_at", OffsetDateTime.class), rs.getString("merchant"),
            rs.getBigDecimal("amount"), rs.getString("wa_status"), rs.getString("wa_doc_no"),
            rs.getObject("synced_at", OffsetDateTime.class));
    }
}
