package com.example.projtrack.auth.ehr;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

/**
 * @param client  none | fake | db
 * @param db      {@code client=db}일 때 e-HR DB 접속·조회 설정 (docs/plans/slice-ehr-db.md §3)
 * @param mapping e-HR 코드값 → 플랫폼 값 변환
 */
@ConfigurationProperties(prefix = "ehr")
public record EhrProperties(String client, Sync sync, Db db, Mapping mapping) {

    public EhrProperties {
        if (db == null) db = new Db(null, null, null, 0, 0, null, null);
        if (mapping == null) mapping = new Mapping(null);
    }

    /**
     * @param abortIfShrinkRatio  직전 성공 대비 사원 수가 이 비율 이상 줄면 중단
     * @param abortIfRevokeOver   이번 회차 신규 회수 인원 하한 기준
     * @param abortIfRevokeRatio  재직자 대비 신규 회수 비율 기준. 회수 인원이 max(over, 재직자×ratio)를 넘으면 중단
     */
    public record Sync(boolean enabled, String cron, double abortIfShrinkRatio,
                       int abortIfRevokeOver, double abortIfRevokeRatio) {}

    /**
     * 접속 정보(url·username·password)는 환경변수·{@code application-local.yml}에만 둔다. 커밋하지 않는다.
     *
     * @param employeeQuery 사원 조회 SQL. 컬럼 별칭이 계약이다 ({@link JdbcEhrClient})
     * @param deptQuery     부서 조회 SQL
     */
    public record Db(String url, String username, String password,
                     int connectTimeoutMs, int queryTimeoutSec,
                     String employeeQuery, String deptQuery) {

        public Db {
            if (connectTimeoutMs <= 0) connectTimeoutMs = 5_000;
            if (queryTimeoutSec <= 0) queryTimeoutSec = 60;
        }

        public boolean configured() {
            return url != null && !url.isBlank();
        }
    }

    /** @param status e-HR 재직상태 원본 코드 → ACTIVE | LEAVE | RETIRED */
    public record Mapping(Map<String, EmploymentStatus> status) {
        public Mapping {
            status = status == null ? Map.of() : Map.copyOf(status);
        }
    }
}
