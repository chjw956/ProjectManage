-- =============================================================================
-- V18: 로그 보강 7b (docs/plans/logging-review.md L-E·L-F·L-G, 결정 L-6·L-7)
--
-- audit_log.action           : ACCESS_EXPIRED (기밀 열람 권한 만료, 매일 배치가 1회 기록)
-- project_access_grant       : expiry_audited_at — 만료를 감사 로그에 남긴 시각 (중복 기록 방지)
-- timeline_event.type        : CHECK가 없어 변경 없음 (PROJECT_CREATED, DOCUMENT_LINKED, DOCUMENT_UNLINKED,
--                              FOLDER_CHANGED, FILE_SAVED)
-- 파일 내려받기 감사(DOWNLOAD)는 기존 action을 쓴다.
-- =============================================================================

ALTER TABLE audit_log DROP CONSTRAINT ck_audit_log_action;
ALTER TABLE audit_log ADD CONSTRAINT ck_audit_log_action CHECK (action IN (
    'READ', 'WRITE', 'MANAGE', 'DOWNLOAD',
    'ACCESS_REQUESTED', 'ACCESS_APPROVED', 'ACCESS_REJECTED', 'ACCESS_REVOKED', 'ACCESS_EXPIRED',
    'ROLE_CHANGED', 'EXPORT', 'EVIDENCE_TYPE_CHANGED', 'SECURITY_CHANGED', 'AUDIT_VIEWED', 'TEMPLATE_CHANGED',
    'DENIED', 'EHR_SYNC_RUN'));

ALTER TABLE project_access_grant ADD COLUMN expiry_audited_at TIMESTAMPTZ;

CREATE INDEX idx_access_grant_expiry ON project_access_grant (expires_at)
    WHERE status = 'APPROVED' AND expiry_audited_at IS NULL;
