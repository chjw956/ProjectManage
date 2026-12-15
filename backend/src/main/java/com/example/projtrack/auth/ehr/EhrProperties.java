package com.example.projtrack.auth.ehr;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

import java.util.List;
import java.util.Map;

/**
 * @param client  none | fake | db
 * @param db      {@code client=db}일 때 e-HR DB 접속·조회 설정 (docs/plans/slice-ehr-db.md §3)
 * @param mapping e-HR 코드값 → 플랫폼 값 변환
 * @param staging 스테이징(회차별 원본) 보관
 */
@ConfigurationProperties(prefix = "ehr")
public record EhrProperties(String client, Sync sync, Db db, Mapping mapping, Staging staging) {

    @ConstructorBinding
    public EhrProperties {
        if (db == null) db = new Db(null, null, null, 0, 0, null, null);
        if (mapping == null) mapping = new Mapping(null);
        if (staging == null) staging = new Staging(0);
    }

    /** 스테이징 없이 쓰던 생성자 (테스트·기존 코드) */
    public EhrProperties(String client, Sync sync, Db db, Mapping mapping) {
        this(client, sync, db, mapping, null);
    }

    /**
     * @param abortIfShrinkRatio  직전 성공 대비 사원 수가 이 비율 이상 줄면 중단
     * @param abortIfRevokeOver   이번 회차 신규 회수 인원 하한 기준
     * @param abortIfRevokeRatio  재직자 대비 신규 회수 비율 기준. 회수 인원이 max(over, 재직자×ratio)를 넘으면 중단
     * @param abortIfInvalidOver  필수값(사번·이름·부서코드)이 빈 행 하한 기준
     * @param abortIfInvalidRatio 전체 대비 필수값이 빈 행 비율. 빈 행이 max(over, 전체×ratio)를 넘으면 중단, 이하면 그 행만 건너뛴다
     */
    public record Sync(boolean enabled, String cron, double abortIfShrinkRatio,
                       int abortIfRevokeOver, double abortIfRevokeRatio,
                       int abortIfInvalidOver, double abortIfInvalidRatio) {

        @ConstructorBinding
        public Sync {
            if (abortIfInvalidOver <= 0) abortIfInvalidOver = 5;
            if (abortIfInvalidRatio <= 0) abortIfInvalidRatio = 0.01;
        }

        public Sync(boolean enabled, String cron, double abortIfShrinkRatio,
                    int abortIfRevokeOver, double abortIfRevokeRatio) {
            this(enabled, cron, abortIfShrinkRatio, abortIfRevokeOver, abortIfRevokeRatio, 0, 0);
        }
    }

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

    /** @param keepRuns 스테이징을 남길 최근 회차 수 (기본 7). 실행 이력은 지우지 않는다 */
    public record Staging(int keepRuns) {
        public Staging {
            if (keepRuns <= 0) keepRuns = 7;
        }
    }

    /**
     * @param status                     e-HR 재직상태 원본 코드 → ACTIVE | LEAVE | RETIRED
     * @param subsidiaryEmpNoPrefixes    이 접두어로 시작하는 사번은 자회사(SUB), 그 외는 본사(HQ). 기본 {@code PA} (V21)
     */
    public record Mapping(Map<String, EmploymentStatus> status, List<String> subsidiaryEmpNoPrefixes) {
        @ConstructorBinding
        public Mapping {
            status = status == null ? Map.of() : Map.copyOf(status);
            subsidiaryEmpNoPrefixes = subsidiaryEmpNoPrefixes == null || subsidiaryEmpNoPrefixes.isEmpty()
                ? List.of("PA") : List.copyOf(subsidiaryEmpNoPrefixes);
        }

        public Mapping(Map<String, EmploymentStatus> status) {
            this(status, null);
        }

        /** 사번 → HQ | SUB */
        public String company(String empNo) {
            if (empNo != null) {
                for (String prefix : subsidiaryEmpNoPrefixes) {
                    if (empNo.strip().startsWith(prefix)) return "SUB";
                }
            }
            return "HQ";
        }
    }
}
