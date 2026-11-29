-- =============================================================
-- V4: 권한 관리 + e-HR 연동 (docs/plans/slice-auth-ehr.md §3)
--   app_user        : e-HR 동기화 필드 (사번, 부서코드, 직급·직책, 재직상태)
--   project         : 주관 부서 (팀장 조회 범위 판정)
--   dept            : 부서 (e-HR 동기화)
--   app_user_role   : 전역 역할 (ADMIN, FINANCE, GOV_MANAGER)
--   ehr_sync_run    : 동기화 실행 이력
--   ehr_change_log  : 사용자 단위 변경 기록
--   notification    : 앱 내 알림
-- 조회 범위·팀장 여부는 저장하지 않고 요청 시 계산한다.
-- =============================================================

-- -------------------------
-- app_user: e-HR 필드
-- 기존 행이 있으므로 emp_no는 NULL 허용, employment_status는 DEFAULT로 채운다.
-- -------------------------
ALTER TABLE app_user
    ADD COLUMN emp_no            VARCHAR(50),
    ADD COLUMN dept_code         VARCHAR(50),
    ADD COLUMN rank_name         VARCHAR(100),
    ADD COLUMN position_code     VARCHAR(50),
    ADD COLUMN is_dept_head      BOOLEAN      NOT NULL DEFAULT FALSE,
    ADD COLUMN employment_status VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE'
        CHECK (employment_status IN ('ACTIVE', 'LEAVE', 'RETIRED')),
    ADD COLUMN ehr_synced_at     TIMESTAMPTZ;

ALTER TABLE app_user ADD CONSTRAINT uq_app_user_emp_no UNIQUE (emp_no);
CREATE INDEX idx_app_user_dept ON app_user(dept_code);

-- -------------------------
-- project: 주관 부서 (NULL이면 팀장 조회 대상 아님)
-- -------------------------
ALTER TABLE project ADD COLUMN owner_dept_code VARCHAR(50);
CREATE INDEX idx_project_owner_dept ON project(owner_dept_code);

-- -------------------------
-- dept (부서)
-- -------------------------
CREATE TABLE dept (
    dept_code        VARCHAR(50)  PRIMARY KEY,
    dept_name        VARCHAR(200) NOT NULL,
    parent_dept_code VARCHAR(50),
    active           BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by       VARCHAR(100) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by       VARCHAR(100) NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- -------------------------
-- app_user_role (전역 역할, 시스템 관리자가 지정)
-- -------------------------
CREATE TABLE app_user_role (
    user_role_id BIGSERIAL    PRIMARY KEY,
    user_id      BIGINT       NOT NULL REFERENCES app_user(user_id),
    role         VARCHAR(20)  NOT NULL CHECK (role IN ('ADMIN', 'FINANCE', 'GOV_MANAGER')),
    created_by   VARCHAR(100) NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by   VARCHAR(100) NOT NULL,
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_app_user_role UNIQUE (user_id, role)
);

CREATE INDEX idx_app_user_role_user ON app_user_role(user_id);

-- -------------------------
-- ehr_sync_run (동기화 실행 이력)
-- -------------------------
CREATE TABLE ehr_sync_run (
    run_id             BIGSERIAL    PRIMARY KEY,
    started_at         TIMESTAMPTZ  NOT NULL,
    finished_at        TIMESTAMPTZ,
    status             VARCHAR(20)  NOT NULL CHECK (status IN ('RUNNING', 'SUCCESS', 'FAILED', 'ABORTED')),
    fetched_count      INT,
    created_count      INT,
    updated_count      INT,
    revoked_count      INT,
    dept_changed_count INT,
    failed_count       INT,
    message            TEXT,
    created_by         VARCHAR(100) NOT NULL,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by         VARCHAR(100) NOT NULL,
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_ehr_sync_run_status ON ehr_sync_run(status, started_at DESC);

-- -------------------------
-- ehr_change_log (사용자 단위 변경 기록)
-- 사업의 변경이 아니므로 timeline_event에 넣지 않는다.
-- -------------------------
CREATE TABLE ehr_change_log (
    change_id    BIGSERIAL    PRIMARY KEY,
    run_id       BIGINT       NOT NULL REFERENCES ehr_sync_run(run_id),
    user_id      BIGINT       NOT NULL REFERENCES app_user(user_id),
    change_type  VARCHAR(30)  NOT NULL CHECK (change_type IN
                     ('CREATED', 'DEPT_CHANGED', 'STATUS_CHANGED', 'POSITION_CHANGED', 'PROFILE_CHANGED')),
    before_state JSONB,
    after_state  JSONB,
    created_by   VARCHAR(100) NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by   VARCHAR(100) NOT NULL,
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_ehr_change_log_run  ON ehr_change_log(run_id);
CREATE INDEX idx_ehr_change_log_user ON ehr_change_log(user_id);

-- -------------------------
-- notification (앱 내 알림)
-- -------------------------
CREATE TABLE notification (
    notification_id BIGSERIAL    PRIMARY KEY,
    recipient_id    BIGINT       NOT NULL REFERENCES app_user(user_id),
    project_id      BIGINT       REFERENCES project(project_id),
    type            VARCHAR(50)  NOT NULL CHECK (type IN ('MEMBER_DEPT_CHANGED', 'PM_REVOKED')),
    message         TEXT         NOT NULL,
    read_at         TIMESTAMPTZ,
    created_by      VARCHAR(100) NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by      VARCHAR(100) NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_notification_recipient ON notification(recipient_id, read_at);
CREATE INDEX idx_notification_project   ON notification(project_id);

-- project_member: 사용자별 활성 참여 조회 (권한 판정·회수)
CREATE INDEX idx_project_member_user_project ON project_member(user_id, project_id);
