package com.example.projtrack.docqa.answer;

import com.example.projtrack.docqa.interpret.QuestionInterpreter.Entry;
import com.example.projtrack.docqa.interpret.QuestionInterpreter.Kind;
import com.example.projtrack.evidence.EvidenceTypeService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;

/**
 * 질문 해석용 이름 사전 (slice-evidence-qa.md §C "대상 찾기"). 질문을 받을 때마다 그 사업 것만 읽는다.
 * 이름과 ID만 읽고 금액은 읽지 않는다.
 */
@Repository
@RequiredArgsConstructor
public class DocQaDictionary {

    private final JdbcTemplate jdbc;

    public List<Entry> load(long projectId) {
        List<Entry> out = new ArrayList<>();
        jdbc.query("SELECT evidence_type_id, name, aliases FROM evidence_type WHERE active ORDER BY sort_order, evidence_type_id",
            rs -> {
                out.add(new Entry(Kind.EVIDENCE_TYPE, rs.getLong(1), rs.getString(2),
                    EvidenceTypeService.splitAliases(rs.getString(3)), null));
            });
        jdbc.query("SELECT payment_id, name, pay_type FROM payment WHERE project_id = ? ORDER BY planned_date, payment_id",
            rs -> {
                out.add(new Entry(Kind.PAYMENT, rs.getLong(1), rs.getString(2), List.of(), rs.getString(3)));
            }, projectId);
        jdbc.query("""
            SELECT o.obligation_id, o.title FROM obligation o JOIN gov_grant g ON g.grant_id = o.grant_id
            WHERE g.project_id = ? ORDER BY o.deadline, o.obligation_id""",
            rs -> {
                out.add(new Entry(Kind.OBLIGATION, rs.getLong(1), rs.getString(2)));
            }, projectId);
        jdbc.query("""
            SELECT b.line_id, b.item_name FROM budget_line b JOIN gov_grant g ON g.grant_id = b.grant_id
            WHERE g.project_id = ? ORDER BY b.line_id""",
            rs -> {
                out.add(new Entry(Kind.BUDGET_LINE, rs.getLong(1), rs.getString(2)));
            }, projectId);
        return out;
    }

    /** INTERNAL / GOV */
    public String projectType(long projectId) {
        return jdbc.queryForList("SELECT type FROM project WHERE project_id = ?", String.class, projectId)
            .stream().findFirst().orElse(null);
    }
}
