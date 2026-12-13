-- =============================================================================
-- V19: 알림 채널 6b (docs/plans/slice-notify.md, 결정 N-1~N-7)
--
-- notification_delivery   : 메일·메신저 발송 대기(아웃박스). 알림과 같은 트랜잭션에서 넣고, 커밋 뒤·재시도 배치가 보낸다.
--                           보낸 지 90일 지나면 정리한다 (알림 원본은 남는다, 감사 로그 아님)
-- notification_preference : 사용자별 수신 설정 (기본값과 다른 것만)
-- audit_log.action        : NOTIFY_RETRY (관리자가 실패 발송을 다시 대기로)
-- =============================================================================

CREATE TABLE notification_delivery (
    delivery_id      BIGSERIAL    PRIMARY KEY,
    notification_id  BIGINT       NOT NULL REFERENCES notification(notification_id) ON DELETE CASCADE,
    channel          VARCHAR(20)  NOT NULL CHECK (channel IN ('MAIL', 'MESSENGER')),
    recipient_id     BIGINT       NOT NULL REFERENCES app_user(user_id),
    address          VARCHAR(300) NOT NULL,
    status           VARCHAR(20)  NOT NULL CHECK (status IN ('PENDING', 'SENT', 'FAILED')),
    attempts         INT          NOT NULL DEFAULT 0,
    next_attempt_at  TIMESTAMPTZ,
    last_error       VARCHAR(500),
    sent_at          TIMESTAMPTZ,
    created_by       VARCHAR(100) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by       VARCHAR(100) NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_delivery_pending ON notification_delivery (next_attempt_at) WHERE status = 'PENDING';
CREATE INDEX idx_delivery_channel ON notification_delivery (channel, status, updated_at);
CREATE INDEX idx_delivery_notification ON notification_delivery (notification_id);

CREATE TABLE notification_preference (
    user_id     BIGINT       NOT NULL REFERENCES app_user(user_id),
    type        VARCHAR(50)  NOT NULL,
    channel     VARCHAR(20)  NOT NULL CHECK (channel IN ('MAIL', 'MESSENGER')),
    enabled     BOOLEAN      NOT NULL,
    created_by  VARCHAR(100) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by  VARCHAR(100) NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, type, channel)
);

ALTER TABLE audit_log DROP CONSTRAINT ck_audit_log_action;
ALTER TABLE audit_log ADD CONSTRAINT ck_audit_log_action CHECK (action IN (
    'READ', 'WRITE', 'MANAGE', 'DOWNLOAD',
    'ACCESS_REQUESTED', 'ACCESS_APPROVED', 'ACCESS_REJECTED', 'ACCESS_REVOKED', 'ACCESS_EXPIRED',
    'ROLE_CHANGED', 'EXPORT', 'EVIDENCE_TYPE_CHANGED', 'SECURITY_CHANGED', 'AUDIT_VIEWED', 'TEMPLATE_CHANGED',
    'DENIED', 'EHR_SYNC_RUN', 'NOTIFY_RETRY'));
