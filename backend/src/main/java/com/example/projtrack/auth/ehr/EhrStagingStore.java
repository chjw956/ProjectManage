package com.example.projtrack.auth.ehr;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * e-HR 스테이징(회차별 원본) 저장·정리 (V9, docs/plans/slice-ehr-db.md §4).
 *
 * <p>조회한 값을 손대지 않고 남겨, 검증에 걸리거나 반영 결과가 이상할 때 "e-HR이 무엇을 보냈는지" 확인한다.
 * 엔티티가 아니라 대량 삽입용 표라서 JdbcTemplate으로 쓴다. 호출하는 쪽 트랜잭션 안에서 실행된다.</p>
 */
@Component
public class EhrStagingStore {

    private static final int BATCH = 500;

    private final JdbcTemplate jdbc;

    public EhrStagingStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void save(Long runId, String actor, List<EhrEmployee> employees, List<EhrDept> depts) {
        jdbc.batchUpdate("""
                INSERT INTO ehr_stg_dept (run_id, dept_code, dept_name, parent_dept_code, active, created_by, updated_by)
                VALUES (?, ?, ?, ?, ?, ?, ?)""",
            depts, BATCH, (ps, d) -> {
                ps.setLong(1, runId);
                ps.setString(2, d.deptCode());
                ps.setString(3, d.deptName());
                ps.setString(4, d.parentDeptCode());
                ps.setBoolean(5, d.active());
                ps.setString(6, actor);
                ps.setString(7, actor);
            });
        jdbc.batchUpdate("""
                INSERT INTO ehr_stg_employee (run_id, emp_no, login_id, name, email, dept_code, dept_name, rank_name,
                  position_code, dept_head, status_code, mapped_status, created_by, updated_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
            employees, BATCH, (ps, e) -> {
                ps.setLong(1, runId);
                ps.setString(2, e.empNo());
                ps.setString(3, e.loginId());
                ps.setString(4, e.name());
                ps.setString(5, e.email());
                ps.setString(6, e.deptCode());
                ps.setString(7, e.deptName());
                ps.setString(8, e.rankName());
                ps.setString(9, e.positionCode());
                ps.setBoolean(10, e.deptHead());
                ps.setString(11, e.statusCode());
                ps.setString(12, e.status() == null ? null : e.status().name());
                ps.setString(13, actor);
                ps.setString(14, actor);
            });
    }

    /** 스테이징이 있는 회차 중 최근 {@code keepRuns}개만 남기고 지운다. 실행 이력(ehr_sync_run)은 그대로 둔다. */
    public int purgeOlderThan(int keepRuns) {
        String keep = """
            SELECT run_id FROM (
              SELECT DISTINCT run_id FROM ehr_stg_employee
              UNION SELECT DISTINCT run_id FROM ehr_stg_dept
            ) s ORDER BY run_id DESC LIMIT ?""";
        int removed = jdbc.update("DELETE FROM ehr_stg_employee WHERE run_id NOT IN (" + keep + ")", keepRuns);
        removed += jdbc.update("DELETE FROM ehr_stg_dept WHERE run_id NOT IN (" + keep + ")", keepRuns);
        return removed;
    }

    public int countEmployees(Long runId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM ehr_stg_employee WHERE run_id = ?", Integer.class, runId);
        return n == null ? 0 : n;
    }

    public int countDepts(Long runId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM ehr_stg_dept WHERE run_id = ?", Integer.class, runId);
        return n == null ? 0 : n;
    }
}
