-- =============================================================
-- V9: e-HR 스테이징·dry-run (docs/plans/slice-ehr-db.md §2, §4)
--   ehr_stg_dept / ehr_stg_employee : 회차별 e-HR 원본 값 그대로 (검증·추적용)
--   ehr_sync_run.dry_run            : true면 반영하지 않고 예정 건수만 계산한 회차
--                                     (created/updated/revoked/dept_changed_count = 예정 건수)
-- 스테이징은 최근 N회차(ehr.staging.keep-runs)만 남기고 지운다. 실행 이력(ehr_sync_run)은 남긴다.
-- 조회 SQL이 고른 최소 항목만 담는다 (비밀번호 해시·연락처·생년월일 없음).
-- =============================================================

ALTER TABLE ehr_sync_run
    ADD COLUMN dry_run BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE ehr_stg_dept (
    id               BIGSERIAL    PRIMARY KEY,
    run_id           BIGINT       NOT NULL REFERENCES ehr_sync_run(run_id),
    dept_code        VARCHAR(50),
    dept_name        VARCHAR(200),
    parent_dept_code VARCHAR(50),
    active           BOOLEAN,
    created_by       VARCHAR(100) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by       VARCHAR(100) NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_ehr_stg_dept_run ON ehr_stg_dept(run_id);

CREATE TABLE ehr_stg_employee (
    id            BIGSERIAL    PRIMARY KEY,
    run_id        BIGINT       NOT NULL REFERENCES ehr_sync_run(run_id),
    emp_no        VARCHAR(50),
    login_id      VARCHAR(100),
    name          VARCHAR(100),
    email         VARCHAR(200),
    dept_code     VARCHAR(50),
    dept_name     VARCHAR(200),
    rank_name     VARCHAR(100),
    position_code VARCHAR(50),
    dept_head     BOOLEAN,
    status_code   VARCHAR(50),                       -- e-HR 원본 재직상태 코드
    mapped_status VARCHAR(20)                        -- 매핑 결과. 매핑에 없으면 NULL
        CHECK (mapped_status IN ('ACTIVE', 'LEAVE', 'RETIRED')),
    created_by    VARCHAR(100) NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by    VARCHAR(100) NOT NULL,
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_ehr_stg_employee_run ON ehr_stg_employee(run_id);
