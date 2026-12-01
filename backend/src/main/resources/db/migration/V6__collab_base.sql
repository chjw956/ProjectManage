-- =============================================================
-- V6: 로드맵 1단계 "협업 기반" (docs/plans/slice-collab-base.md §H)
--   app_user_role      : ADMIN → SYS_ADMIN, GOV_MANAGER → PMO (결정 D-1)
--   project_access_grant : 기밀 사업 열람 권한 (PMO 요청 → PM 승인, 최대 30일, D-3)
--   audit_log          : 비참여자 접근·권한 변경 기록 (추가만, D-9)
--   task               : 담당자 사용자 ID
--   notification       : 알림 유형 확장
-- =============================================================

-- -------------------------
-- 이름이 자동으로 붙은 CHECK 제약을 찾아 지우는 헬퍼 (V1·V4는 이름을 지정하지 않았다)
-- -------------------------
CREATE OR REPLACE FUNCTION pg_temp.drop_check(tbl regclass, col text) RETURNS void AS $$
DECLARE c text;
BEGIN
    FOR c IN
        SELECT conname FROM pg_constraint
        WHERE conrelid = tbl AND contype = 'c' AND pg_get_constraintdef(oid) LIKE '%' || col || '%'
    LOOP
        EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', tbl, c);
    END LOOP;
END;
$$ LANGUAGE plpgsql;

-- -------------------------
-- 전역 역할 재정의
-- -------------------------
SELECT pg_temp.drop_check('app_user_role', 'role');

UPDATE app_user_role SET role = 'SYS_ADMIN', updated_by = 'system', updated_at = now() WHERE role = 'ADMIN';
-- GOV_MANAGER와 PMO가 같은 사용자에게 겹치면 중복 행이 되므로 PMO가 이미 있으면 지운다
DELETE FROM app_user_role g
 WHERE g.role = 'GOV_MANAGER'
   AND EXISTS (SELECT 1 FROM app_user_role p WHERE p.user_id = g.user_id AND p.role = 'PMO');
UPDATE app_user_role SET role = 'PMO', updated_by = 'system', updated_at = now() WHERE role = 'GOV_MANAGER';

ALTER TABLE app_user_role
    ADD CONSTRAINT ck_app_user_role_role CHECK (role IN ('SYS_ADMIN', 'PMO', 'FINANCE'));

-- -------------------------
-- 기밀 열람 권한
-- 만료는 expires_at > now() 로 판정한다 (만료 배치 없음)
-- -------------------------
CREATE TABLE project_access_grant (
    grant_id         BIGSERIAL    PRIMARY KEY,
    project_id       BIGINT       NOT NULL REFERENCES project(project_id),
    grantee_user_id  BIGINT       NOT NULL REFERENCES app_user(user_id),
    requested_reason TEXT         NOT NULL,
    requested_days   INT          NOT NULL CHECK (requested_days BETWEEN 1 AND 30),
    status           VARCHAR(20)  NOT NULL CHECK (status IN ('REQUESTED', 'APPROVED', 'REJECTED', 'REVOKED')),
    decided_by       BIGINT       REFERENCES app_user(user_id),
    decided_at       TIMESTAMPTZ,
    decision_comment TEXT,
    expires_at       TIMESTAMPTZ,
    revoked_reason   TEXT,
    created_by       VARCHAR(100) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by       VARCHAR(100) NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_access_grant_project_grantee ON project_access_grant(project_id, grantee_user_id);
CREATE INDEX idx_access_grant_grantee         ON project_access_grant(grantee_user_id);

-- -------------------------
-- 감사 로그 (추가만, 수정·삭제 API 없음)
-- 외래 키를 두지 않는다: 본 작업과 별도 트랜잭션으로 기록하므로 아직 커밋되지 않은 행을 참조할 수 있고,
-- 사용자·사업이 정리돼도 감사 기록은 남아야 한다. 대신 actor_username을 함께 저장한다.
-- -------------------------
CREATE TABLE audit_log (
    audit_id       BIGSERIAL    PRIMARY KEY,
    occurred_at    TIMESTAMPTZ  NOT NULL,
    actor_user_id  BIGINT,
    actor_username VARCHAR(100) NOT NULL,
    action         VARCHAR(30)  NOT NULL CHECK (action IN (
                       'READ', 'WRITE', 'MANAGE', 'DOWNLOAD',
                       'ACCESS_REQUESTED', 'ACCESS_APPROVED', 'ACCESS_REJECTED', 'ACCESS_REVOKED',
                       'ROLE_CHANGED')),
    project_id     BIGINT,
    basis          VARCHAR(20),
    target         VARCHAR(300),
    detail         JSONB,
    created_by     VARCHAR(100) NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by     VARCHAR(100) NOT NULL,
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_audit_log_project ON audit_log(project_id, occurred_at DESC);
CREATE INDEX idx_audit_log_actor   ON audit_log(actor_user_id, occurred_at DESC);

-- -------------------------
-- Task 담당자 사용자 ID (기존 assignee 문자열은 외부 인력·이전 데이터 표시용으로 유지)
-- -------------------------
ALTER TABLE task ADD COLUMN assignee_user_id BIGINT REFERENCES app_user(user_id);
CREATE INDEX idx_task_assignee_user ON task(assignee_user_id);

-- -------------------------
-- 알림 유형 확장
-- -------------------------
SELECT pg_temp.drop_check('notification', 'type');

ALTER TABLE notification
    ADD CONSTRAINT ck_notification_type CHECK (type IN (
        'MEMBER_DEPT_CHANGED', 'PM_REVOKED',
        'MEMBER_ADDED', 'TASK_ASSIGNED', 'ACCESS_REQUESTED', 'ACCESS_DECIDED'));
