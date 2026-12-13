-- =============================================================================
-- V14: 관리자 콘솔 5a (slice-admin.md §B·§D, 결정 A-2·A-3)
--
-- project.archived_*  : 보관(종료). 상태 신호(계산)와 별개의 생애주기. 보관 사업은 읽기 전용
-- project.status      : V1의 저장 신호(NORMAL·CAUTION·DANGER·CLOSED). 신호는 ProjectStatusCalculator가 계산하므로 지운다.
--                       CLOSED였던 사업은 보관으로 옮긴다 (보관자 모름 → NULL, 사유에 남김)
-- audit_log.action    : 보안등급 변경(SECURITY_CHANGED), 감사 로그 조회(AUDIT_VIEWED), 사업 보관·해제는 MANAGE
-- =============================================================================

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

ALTER TABLE project
    ADD COLUMN archived_at     TIMESTAMPTZ,
    ADD COLUMN archived_by     BIGINT REFERENCES app_user(user_id),
    ADD COLUMN archived_reason TEXT;

UPDATE project
   SET archived_at = updated_at, archived_reason = '이전 데이터: 종료 상태(CLOSED)에서 옮김'
 WHERE status = 'CLOSED';

ALTER TABLE project DROP COLUMN status;

SELECT pg_temp.drop_check('audit_log', 'action');
ALTER TABLE audit_log ADD CONSTRAINT ck_audit_log_action CHECK (action IN (
    'READ', 'WRITE', 'MANAGE', 'DOWNLOAD',
    'ACCESS_REQUESTED', 'ACCESS_APPROVED', 'ACCESS_REJECTED', 'ACCESS_REVOKED',
    'ROLE_CHANGED', 'EXPORT', 'EVIDENCE_TYPE_CHANGED', 'SECURITY_CHANGED', 'AUDIT_VIEWED'));

CREATE INDEX idx_audit_log_occurred ON audit_log(occurred_at DESC);
