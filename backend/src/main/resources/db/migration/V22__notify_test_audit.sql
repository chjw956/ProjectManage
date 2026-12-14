-- =============================================================================
-- V22: 알림 테스트 메일 기록 (docs/plans/slice-notify.md §K)
--
-- audit_log.action : NOTIFY_TEST (SYS_ADMIN이 관리자 콘솔에서 SMTP 설정 확인용 메일을 보냄)
-- =============================================================================

ALTER TABLE audit_log DROP CONSTRAINT ck_audit_log_action;
ALTER TABLE audit_log ADD CONSTRAINT ck_audit_log_action CHECK (action IN (
    'READ', 'WRITE', 'MANAGE', 'DOWNLOAD',
    'ACCESS_REQUESTED', 'ACCESS_APPROVED', 'ACCESS_REJECTED', 'ACCESS_REVOKED', 'ACCESS_EXPIRED',
    'ROLE_CHANGED', 'EXPORT', 'EVIDENCE_TYPE_CHANGED', 'SECURITY_CHANGED', 'AUDIT_VIEWED', 'TEMPLATE_CHANGED',
    'DENIED', 'EHR_SYNC_RUN', 'NOTIFY_RETRY', 'NOTIFY_TEST',
    'LOGIN', 'LOGIN_FAILED', 'LOGOUT'));
