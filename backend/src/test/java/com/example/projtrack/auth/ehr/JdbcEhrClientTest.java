package com.example.projtrack.auth.ehr;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 가상 e-HR 스키마(MariaDB)로 JdbcEhrClient를 확인한다. 데이터는 전부 가상이다.
 * 테이블 구조는 hub-portal 조사 결과(docs/plans/ehr-schema-notes.md)를 줄여서 흉내 낸다.
 */
@Testcontainers
class JdbcEhrClientTest {

    @Container
    static final MariaDBContainer MARIADB = new MariaDBContainer("mariadb:11")
        .withDatabaseName("hub-portal")
        .withCommand("--character-set-server=latin1"); // 운영 서버처럼 기본 문자셋이 latin1

    private final List<JdbcEhrClient> clients = new ArrayList<>();

    @BeforeAll
    static void createVirtualEhr() throws Exception {
        try (Connection con = DriverManager.getConnection(url(), MARIADB.getUsername(), MARIADB.getPassword());
             Statement st = con.createStatement()) {
            st.execute("""
                CREATE TABLE sys_dept (dept_cd VARCHAR(20) PRIMARY KEY, dept_name VARCHAR(100), up_dept_cd VARCHAR(20),
                  use_flag CHAR(1)) DEFAULT CHARSET = utf8mb4""");
            st.execute("""
                CREATE TABLE sys_user (emp_no VARCHAR(20) PRIMARY KEY, login_id VARCHAR(50), user_name VARCHAR(50),
                  login_pwd VARCHAR(200), email VARCHAR(100), dept_cd VARCHAR(20), job_cd VARCHAR(10), spot_cd VARCHAR(10),
                  retire_flag CHAR(1), retire_date VARCHAR(8)) DEFAULT CHARSET = utf8mb4""");
            st.execute("""
                CREATE TABLE sys_code_mst (code_grp_cd VARCHAR(20), code VARCHAR(20), code_name VARCHAR(100),
                  PRIMARY KEY (code_grp_cd, code)) DEFAULT CHARSET = utf8mb4""");
            st.execute("""
                INSERT INTO sys_dept VALUES
                  ('D100', '가상본부', '', 'Y'),
                  ('D110', '가상개발팀', 'D100', 'Y'),
                  ('D190', '가상폐지팀', 'D100', 'N')""");
            st.execute("INSERT INTO sys_code_mst VALUES ('SPOT_CD', '10', '책임'), ('SPOT_CD', '20', '선임')");
            st.execute("""
                INSERT INTO sys_user VALUES
                  ('T0001', 'vtest1', '가상일', 'hash-1', 'vtest1@example.invalid', 'D110', '33', '10', 'N', ''),
                  ('T0002', 'vtest2', '가상이', 'hash-2', 'vtest2@example.invalid', 'D110', '01', '20', 'N', NULL),
                  ('T0003', ' ', '가상삼', 'hash-3', 'vtest3@example.invalid', 'D110', '38', '99', 'Y', '20261130'),
                  ('T0004', 'vtest4', '가상사', 'hash-4', 'vtest4@example.invalid', 'D999', NULL, NULL, 'N', NULL),
                  ('T0005', 'vtest5', '가상오', 'hash-5', NULL, 'D110', NULL, NULL, 'N', NULL),
                  ('T0006', 'vtest6', '가상육', 'hash-6', '  ', 'D110', NULL, NULL, 'N', NULL),
                  ('api', 'api', '가상API', 'hash-7', 'vtest1@example.invalid', 'D110', NULL, NULL, 'N', NULL),
                  ('admin22', 'admin22', '가상관리자', 'hash-8', 'RRR@gmail.com', 'D110', NULL, NULL, 'N', NULL)""");
        }
    }

    @AfterEach
    void closeClients() {
        clients.forEach(JdbcEhrClient::close);
    }

    // ---- 실제 설정(application.yaml)의 SQL ----

    @Test
    void configuredQueries_readEmployeesWithKoreanText() throws Exception {
        JdbcEhrClient client = client(configured());

        List<EhrEmployee> employees = client.fetchAllEmployees();

        // 이메일 없는 사람(NULL·공백)과 시스템·테스트 계정은 가져오지 않는다 (결정 E-14)
        assertThat(employees).extracting(EhrEmployee::empNo)
            .containsExactlyInAnyOrder("T0001", "T0002", "T0003", "T0004");
        EhrEmployee head = find(employees, "T0001");
        assertThat(head.name()).isEqualTo("가상일");
        assertThat(head.loginId()).isEqualTo("vtest1");
        assertThat(head.deptCode()).isEqualTo("D110");
        assertThat(head.deptName()).isEqualTo("가상개발팀");
        assertThat(head.rankName()).isEqualTo("책임");
        assertThat(head.positionCode()).isEqualTo("33");
        assertThat(head.deptHead()).isTrue();
        assertThat(head.status()).isEqualTo(EmploymentStatus.ACTIVE);

        EhrEmployee member = find(employees, "T0002");
        assertThat(member.deptHead()).isFalse();
        assertThat(member.email()).isEqualTo("vtest2@example.invalid");

        EhrEmployee retired = find(employees, "T0003");
        assertThat(retired.status()).isEqualTo(EmploymentStatus.RETIRED);
        assertThat(retired.deptHead()).isTrue();     // 38 = 총괄팀장 (E-8)
        assertThat(retired.loginId()).isNull();     // 공백은 없음으로
        assertThat(retired.email()).isEqualTo("vtest3@example.invalid");
        assertThat(retired.rankName()).isNull();    // 코드표에 없는 직위 (E-11)

        EhrEmployee unknownDept = find(employees, "T0004");
        assertThat(unknownDept.deptCode()).isEqualTo("D999");
        assertThat(unknownDept.deptName()).isNull();
    }

    @Test
    void configuredQueries_readDeptsWithParentAndActive() throws Exception {
        List<EhrDept> depts = client(configured()).fetchAllDepts();

        assertThat(depts).containsExactlyInAnyOrder(
            new EhrDept("D100", "가상본부", null, true),
            new EhrDept("D110", "가상개발팀", "D100", true),
            new EhrDept("D190", "가상폐지팀", "D100", false));
    }

    @Test
    void configuredEmployeeQuery_doesNotSelectSensitiveColumns() throws Exception {
        String sql = configured().db().employeeQuery().toLowerCase();
        assertThat(sql).doesNotContain("login_pwd", "mobile_no", "birth_date", "sex_cd", "select *");
    }

    // ---- 오류 ----

    @Test
    void unknownStatusCode_keepsRawCodeWithNullStatus() {
        JdbcEhrClient client = client(props(
            "SELECT emp_no, user_name AS name, dept_cd AS dept_code, retire_flag AS status_code FROM sys_user",
            Map.of("N", EmploymentStatus.ACTIVE)));   // Y가 매핑에 없다 → 동기화가 회차를 중단한다

        List<EhrEmployee> employees = client.fetchAllEmployees();

        EhrEmployee retired = find(employees, "T0003");
        assertThat(retired.statusCode()).isEqualTo("Y");
        assertThat(retired.status()).isNull();
        EhrEmployee active = find(employees, "T0001");
        assertThat(active.statusCode()).isEqualTo("N");
        assertThat(active.status()).isEqualTo(EmploymentStatus.ACTIVE);
    }

    @Test
    void missingRequiredAlias_failsWithAliasNames() {
        JdbcEhrClient client = client(props(
            "SELECT emp_no, user_name, dept_cd AS dept_code, retire_flag AS status_code FROM sys_user",
            Map.of("N", EmploymentStatus.ACTIVE, "Y", EmploymentStatus.RETIRED)));

        assertThatThrownBy(client::fetchAllEmployees)
            .isInstanceOf(JdbcEhrClient.EhrDataException.class)
            .hasMessageContaining("필수 별칭이 없습니다: name");
    }

    @Test
    void optionalAliasesMayBeOmitted() {
        JdbcEhrClient client = client(props(
            "SELECT emp_no, user_name AS name, dept_cd AS dept_code, retire_flag AS status_code FROM sys_user",
            Map.of("N", EmploymentStatus.ACTIVE, "Y", EmploymentStatus.RETIRED)));

        EhrEmployee e = find(client.fetchAllEmployees(), "T0001");
        assertThat(e.loginId()).isNull();
        assertThat(e.deptHead()).isFalse();
    }

    @Test
    void missingUrl_failsWithoutConnecting() {
        EhrProperties p = new EhrProperties("db", null,
            new EhrProperties.Db("", "u", "p", 0, 0, "SELECT 1", "SELECT 1"),
            new EhrProperties.Mapping(Map.of("N", EmploymentStatus.ACTIVE)));

        assertThatThrownBy(() -> client(p).fetchAllDepts())
            .isInstanceOf(JdbcEhrClient.EhrDataException.class)
            .hasMessage("e-HR DB 설정 없음 (ehr.db.url)");
    }

    @Test
    void emptyStatusMapping_fails() {
        JdbcEhrClient client = client(props("SELECT 1", Map.of()));
        assertThatThrownBy(client::fetchAllEmployees)
            .isInstanceOf(JdbcEhrClient.EhrDataException.class)
            .hasMessageContaining("ehr.mapping.status");
    }

    @Test
    void sqlError_hidesConnectionDetails() {
        JdbcEhrClient client = client(props(
            "SELECT emp_no FROM no_such_table", Map.of("N", EmploymentStatus.ACTIVE)));

        assertThatThrownBy(client::fetchAllEmployees)
            .isInstanceOf(JdbcEhrClient.EhrDataException.class)
            .hasMessageStartingWith("e-HR DB 조회 실패 (ehr.db.employee-query)")
            .satisfies(e -> assertThat(e.getMessage())
                .doesNotContain(MARIADB.getHost() + ":" + MARIADB.getFirstMappedPort(), MARIADB.getPassword()));
    }

    @Test
    void flagParsing() {
        assertThat(JdbcEhrClient.flag("Y", false)).isTrue();
        assertThat(JdbcEhrClient.flag("1", false)).isTrue();
        assertThat(JdbcEhrClient.flag("true", false)).isTrue();
        assertThat(JdbcEhrClient.flag("N", true)).isFalse();
        assertThat(JdbcEhrClient.flag("0", true)).isFalse();
        assertThat(JdbcEhrClient.flag(null, true)).isTrue();
        assertThat(JdbcEhrClient.flag("?", false)).isFalse();
    }

    // ---- 도우미 ----

    private static String url() {
        return MARIADB.getJdbcUrl() + "?characterEncoding=utf8mb4";
    }

    private JdbcEhrClient client(EhrProperties p) {
        JdbcEhrClient c = new JdbcEhrClient(p);
        clients.add(c);
        return c;
    }

    private static EhrProperties props(String employeeSql, Map<String, EmploymentStatus> status) {
        return new EhrProperties("db", null,
            new EhrProperties.Db(url(), MARIADB.getUsername(), MARIADB.getPassword(), 0, 0,
                employeeSql, "SELECT dept_cd AS dept_code, dept_name FROM sys_dept"),
            new EhrProperties.Mapping(status));
    }

    /** application.yaml의 ehr.* 를 그대로 바인딩하고 접속 정보만 테스트 컨테이너로 바꾼다. */
    private static EhrProperties configured() throws Exception {
        List<PropertySource<?>> loaded = new YamlPropertySourceLoader()
            .load("application", new ClassPathResource("application.yaml"));
        MutablePropertySources sources = new MutablePropertySources();
        loaded.forEach(sources::addLast);
        EhrProperties p = new Binder(ConfigurationPropertySources.from(sources))
            .bind("ehr", EhrProperties.class).get();
        return new EhrProperties("db", p.sync(),
            new EhrProperties.Db(url(), MARIADB.getUsername(), MARIADB.getPassword(),
                p.db().connectTimeoutMs(), p.db().queryTimeoutSec(), p.db().employeeQuery(), p.db().deptQuery()),
            p.mapping());
    }

    private static EhrEmployee find(List<EhrEmployee> list, String empNo) {
        return list.stream().filter(e -> e.empNo().equals(empNo)).findFirst().orElseThrow();
    }
}
