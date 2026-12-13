package com.example.projtrack.collab;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.NoSuchElementException;

/**
 * 댓글·관찰자·첨부의 대상(유형 + ID) → 소속 사업 ID와 표시 이름.
 * 대상은 외래 키로 묶을 수 없으므로 서비스가 존재와 사업 일치를 검증한다.
 * 증빙(EVIDENCE)은 증빙 항목 1건 — 표시 이름은 증빙 유형 이름.
 */
@Component
@RequiredArgsConstructor
public class TargetResolver {

    public record Target(String type, Long id, Long projectId, String name) {}

    /** 유형 → (테이블, PK, 표시 이름 컬럼) */
    private static final Map<String, String[]> TABLES = Map.of(
        "TASK", new String[]{"task", "task_id", "name"},
        "ISSUE", new String[]{"issue", "issue_id", "title"},
        "DECISION", new String[]{"decision", "decision_id", "content"},
        "PAYMENT", new String[]{"payment", "payment_id", "name"},
        "EVIDENCE", new String[]{"evidence_item e JOIN evidence_type t USING (evidence_type_id)", "e.evidence_item_id", "t.name"});

    private final JdbcTemplate jdbc;

    public static boolean supported(String type) {
        return TABLES.containsKey(type);
    }

    /** 대상이 없거나 다른 사업의 것이면 404 (다른 사업 대상 존재 여부를 드러내지 않는다) */
    public Target require(String type, Long id, Long projectId) {
        String[] t = TABLES.get(type);
        if (t == null) {
            throw new IllegalArgumentException("지원하지 않는 대상 유형입니다: " + type);
        }
        var rows = jdbc.queryForList(
            "SELECT project_id, " + t[2] + " AS name FROM " + t[0] + " WHERE " + t[1] + " = ?", id);
        if (rows.isEmpty() || !projectId.equals(((Number) rows.get(0).get("project_id")).longValue())) {
            throw new NoSuchElementException(type + " not found: " + id);
        }
        String name = (String) rows.get(0).get("name");
        return new Target(type, id, projectId, name != null && name.length() > 80 ? name.substring(0, 80) + "…" : name);
    }

    /** 표시 이름만 (없으면 null) */
    public String nameOf(String type, Long id) {
        String[] t = TABLES.get(type);
        if (t == null) return null;
        var rows = jdbc.queryForList("SELECT " + t[2] + " AS name FROM " + t[0] + " WHERE " + t[1] + " = ?", id);
        if (rows.isEmpty()) return null;
        String name = (String) rows.get(0).get("name");
        return name != null && name.length() > 80 ? name.substring(0, 80) + "…" : name;
    }
}
