-- =============================================================================
-- V17: 로그 보강 7a (docs/plans/logging-review.md L-B·L-D, 결정 L-3·L-5)
--
-- audit_log.action : DENIED(권한 거부 시도, 같은 사람·사업 10분 1건), EHR_SYNC_RUN(관리자 수동 동기화)
-- audit_log 보호   : UPDATE·DELETE를 트리거로 거부한다 (추가만). TRUNCATE는 행 트리거가 막지 않으므로
--                    운영 DB의 애플리케이션 계정에는 TRUNCATE 권한을 주지 않는다 (로컬 시드만 TRUNCATE).
--                    보관 기간 정리는 정보보안 규정 확정 뒤 별도 절차로 한다.
-- =============================================================================

ALTER TABLE audit_log DROP CONSTRAINT ck_audit_log_action;
ALTER TABLE audit_log ADD CONSTRAINT ck_audit_log_action CHECK (action IN (
    'READ', 'WRITE', 'MANAGE', 'DOWNLOAD',
    'ACCESS_REQUESTED', 'ACCESS_APPROVED', 'ACCESS_REJECTED', 'ACCESS_REVOKED',
    'ROLE_CHANGED', 'EXPORT', 'EVIDENCE_TYPE_CHANGED', 'SECURITY_CHANGED', 'AUDIT_VIEWED', 'TEMPLATE_CHANGED',
    'DENIED', 'EHR_SYNC_RUN'));

CREATE OR REPLACE FUNCTION audit_log_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '감사 로그는 고치거나 지울 수 없습니다 (audit_id=%)', OLD.audit_id
        USING ERRCODE = 'insufficient_privilege';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_audit_log_append_only
    BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION audit_log_append_only();

CREATE INDEX idx_audit_log_action ON audit_log (action, occurred_at DESC);
