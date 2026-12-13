-- =============================================================================
-- V20: 로그인 기록 (docs/plans/pilot-auth-deploy.md A-3, 결정 PD-4)
--
-- audit_log.action : LOGIN(성공), LOGIN_FAILED(AD 거부·잠금, 계정 이름만), LOGOUT
--                    AD는 맞지만 미등록·재직 아님은 기존 DENIED(required ACTIVE_USER)
-- =============================================================================

ALTER TABLE audit_log DROP CONSTRAINT ck_audit_log_action;
ALTER TABLE audit_log ADD CONSTRAINT ck_audit_log_action CHECK (action IN (
    'READ', 'WRITE', 'MANAGE', 'DOWNLOAD',
    'ACCESS_REQUESTED', 'ACCESS_APPROVED', 'ACCESS_REJECTED', 'ACCESS_REVOKED', 'ACCESS_EXPIRED',
    'ROLE_CHANGED', 'EXPORT', 'EVIDENCE_TYPE_CHANGED', 'SECURITY_CHANGED', 'AUDIT_VIEWED', 'TEMPLATE_CHANGED',
    'DENIED', 'EHR_SYNC_RUN', 'NOTIFY_RETRY',
    'LOGIN', 'LOGIN_FAILED', 'LOGOUT'));
