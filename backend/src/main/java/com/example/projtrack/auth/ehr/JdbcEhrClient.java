package com.example.projtrack.auth.ehr;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * e-HR DB(사내망 MariaDB)를 조회 전용으로 읽는다 ({@code ehr.client=db}, docs/plans/slice-ehr-db.md §3).
 *
 * <p>테이블·컬럼명은 코드에 두지 않는다. 설정의 조회 SQL이 아래 <b>별칭</b>으로 결과를 내면 된다.</p>
 * <ul>
 *   <li>사원: {@code emp_no}·{@code name}·{@code dept_code}·{@code status_code} 필수,
 *       {@code login_id}·{@code email}·{@code dept_name}·{@code rank_name}·{@code position_code}·{@code dept_head} 선택</li>
 *   <li>부서: {@code dept_code}·{@code dept_name} 필수, {@code parent_dept_code}·{@code active} 선택</li>
 * </ul>
 *
 * <p>e-HR DataSource는 스프링 빈으로 등록하지 않는다(등록하면 기본 PostgreSQL 자동 설정이 꺼진다).
 * 처음 조회할 때 작은 읽기 전용 풀을 만들고, 앱 종료 시 닫는다. 동기화 배치에서만 호출된다.</p>
 *
 * <p>재직상태 코드가 매핑에 없으면 예외를 던져 회차를 실패시킨다(결정 E-6). 짐작해서 권한을 회수하지 않는다.</p>
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "ehr.client", havingValue = "db")
public class JdbcEhrClient implements EhrClient {

    static final List<String> EMPLOYEE_REQUIRED = List.of("emp_no", "name", "dept_code", "status_code");
    static final List<String> DEPT_REQUIRED = List.of("dept_code", "dept_name");
    private static final int FETCH_SIZE = 1_000;

    private final EhrProperties.Db db;
    private final StatusCodeMapper statusMapper;
    private HikariDataSource dataSource;

    public JdbcEhrClient(EhrProperties props) {
        this.db = props.db();
        this.statusMapper = new StatusCodeMapper(props.mapping().status());
    }

    @Override
    public List<EhrEmployee> fetchAllEmployees() {
        if (statusMapper.isEmpty()) {
            throw new EhrDataException("재직상태 매핑이 없습니다 (ehr.mapping.status)");
        }
        List<EhrEmployee> result = new ArrayList<>();
        Set<String> unknownCodes = new TreeSet<>();
        query(db.employeeQuery(), "ehr.db.employee-query", EMPLOYEE_REQUIRED, (rs, cols) -> {
            String rawStatus = text(rs, "status_code");
            EmploymentStatus status = statusMapper.map(rawStatus).orElse(null);
            if (status == null) {
                unknownCodes.add(rawStatus == null ? "(빈 값)" : rawStatus.strip());
                return;
            }
            result.add(new EhrEmployee(
                text(rs, "emp_no"),
                optText(rs, cols, "login_id"),
                text(rs, "name"),
                optText(rs, cols, "email"),
                text(rs, "dept_code"),
                optText(rs, cols, "dept_name"),
                optText(rs, cols, "rank_name"),
                optText(rs, cols, "position_code"),
                flag(optText(rs, cols, "dept_head"), false),
                status));
        });
        if (!unknownCodes.isEmpty()) {
            throw new EhrDataException("매핑에 없는 재직상태 코드: " + String.join(", ", unknownCodes)
                + " (ehr.mapping.status에 추가한 뒤 다시 실행)");
        }
        return result;
    }

    @Override
    public List<EhrDept> fetchAllDepts() {
        List<EhrDept> result = new ArrayList<>();
        query(db.deptQuery(), "ehr.db.dept-query", DEPT_REQUIRED, (rs, cols) -> result.add(new EhrDept(
            text(rs, "dept_code"),
            text(rs, "dept_name"),
            optText(rs, cols, "parent_dept_code"),
            flag(optText(rs, cols, "active"), true))));
        return result;
    }

    @PreDestroy
    synchronized void close() {
        if (dataSource != null) {
            dataSource.close();
            dataSource = null;
        }
    }

    // ---- 내부 ----

    @FunctionalInterface
    private interface RowHandler {
        void handle(ResultSet rs, Set<String> columns) throws SQLException;
    }

    private void query(String sql, String settingName, List<String> required, RowHandler handler) {
        if (sql == null || sql.isBlank()) {
            throw new EhrDataException("조회 SQL이 없습니다 (" + settingName + ")");
        }
        try (Connection con = dataSource().getConnection();
             Statement st = con.createStatement()) {
            st.setQueryTimeout(db.queryTimeoutSec());
            st.setFetchSize(FETCH_SIZE);
            try (ResultSet rs = st.executeQuery(sql)) {
                Set<String> columns = columnLabels(rs.getMetaData());
                List<String> missing = required.stream().filter(c -> !columns.contains(c)).toList();
                if (!missing.isEmpty()) {
                    throw new EhrDataException(settingName + " 결과에 필수 별칭이 없습니다: " + String.join(", ", missing));
                }
                while (rs.next()) handler.handle(rs, columns);
            }
        } catch (SQLException e) {
            // 메시지에 접속 주소·계정을 넣지 않는다. 원인은 로그의 예외로 본다.
            log.warn("e-HR DB 조회 실패 ({}): {}", settingName, e.getMessage());
            throw new EhrDataException("e-HR DB 조회 실패 (" + settingName + "): SQLState " + e.getSQLState(), e);
        }
    }

    private synchronized HikariDataSource dataSource() {
        if (!db.configured()) {
            throw new EhrDataException("e-HR DB 설정 없음 (ehr.db.url)");
        }
        if (dataSource == null) {
            HikariConfig c = new HikariConfig();
            c.setPoolName("ehr-db");
            c.setJdbcUrl(db.url());
            c.setUsername(db.username());
            c.setPassword(db.password());
            c.setReadOnly(true);
            c.setMaximumPoolSize(2);
            c.setMinimumIdle(0);
            c.setConnectionTimeout(db.connectTimeoutMs());
            c.setInitializationFailTimeout(-1); // e-HR가 꺼져 있어도 앱 기동·다음 회차에 영향 없게
            dataSource = new HikariDataSource(c);
        }
        return dataSource;
    }

    private static Set<String> columnLabels(ResultSetMetaData md) throws SQLException {
        Set<String> labels = new HashSet<>();
        for (int i = 1; i <= md.getColumnCount(); i++) {
            labels.add(md.getColumnLabel(i).toLowerCase(Locale.ROOT));
        }
        return labels;
    }

    private static String text(ResultSet rs, String column) throws SQLException {
        String v = rs.getString(column);
        if (v == null) return null;
        String t = v.strip();
        return t.isEmpty() ? null : t;
    }

    private static String optText(ResultSet rs, Set<String> columns, String column) throws SQLException {
        return columns.contains(column) ? text(rs, column) : null;
    }

    /** Y·1·TRUE·T → true, N·0·FALSE·F → false, 빈 값 → 기본값 */
    static boolean flag(String v, boolean whenEmpty) {
        if (v == null) return whenEmpty;
        return switch (v.strip().toUpperCase(Locale.ROOT)) {
            case "Y", "1", "TRUE", "T" -> true;
            case "N", "0", "FALSE", "F" -> false;
            default -> whenEmpty;
        };
    }

    /** e-HR 데이터·설정 문제. 동기화 회차는 FAILED가 되고 DB는 바뀌지 않는다. */
    public static class EhrDataException extends RuntimeException {
        public EhrDataException(String message) {
            super(message);
        }

        public EhrDataException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
