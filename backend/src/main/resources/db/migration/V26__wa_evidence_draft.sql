-- =============================================================================
-- V26: WA 법인카드 증적 기안 (docs/plans/slice-wa.md WA-c1, 결정 C-26~C-34)
--
-- wa_evidence_draft : 증적 기안 한 건. 기안 API는 사용자 브라우저가 부르고(C-26) 결과를 알려 온다.
--                     PENDING(예약, 올라갔는지 모름) → DRAFTED → APPROVED·REJECTED, PENDING → CANCELED (C-28)
-- wa_draft_txn      : 기안에 넣은 거래 (반려·취소 뒤에도 무엇을 올렸는지 남긴다)
-- wa_transaction.draft_id : 지금 거래를 잠근 기안 (PENDING·DRAFTED·APPROVED). 반려·취소하면 비운다 → 중복 기안 차단
-- evidence_type     : WA_EVIDENCE_DOC 증적 결재 문서 (기본 대상 없음, WA 집행 항목에만 자동, C-32)
-- audit_log.action  : WA_DRAFT (사내 시스템 쓰기, §H-3)
-- 타임라인 WA_EVIDENCE_* 는 type에 CHECK가 없어 스키마 변경이 없다.
-- =============================================================================

CREATE TABLE wa_evidence_draft (
    draft_id         BIGSERIAL     PRIMARY KEY,
    project_id       BIGINT        NOT NULL REFERENCES project(project_id),
    status           VARCHAR(20)   NOT NULL DEFAULT 'PENDING'
                                   CHECK (status IN ('PENDING', 'DRAFTED', 'APPROVED', 'REJECTED', 'CANCELED')),
    drafter_user_id  BIGINT        NOT NULL REFERENCES app_user(user_id),
    drafter_emp_no   VARCHAR(50)   NOT NULL,
    origin_id        VARCHAR(50)   NOT NULL,
    -- 올린(올릴) 본문 그대로. 미리보기와 같은지 SHA-256으로 확인한다
    body_html        TEXT          NOT NULL,
    body_sha256      CHAR(64)      NOT NULL,
    -- gov / internal + 템플릿 SHA-256 앞 12자
    template_name    VARCHAR(100)  NOT NULL,
    txn_count        INT           NOT NULL CHECK (txn_count > 0),
    -- 그룹웨어 기안 문서 번호 (PM 입력, 선택, C-30)
    wa_draft_no      VARCHAR(100),
    -- API: 브라우저가 기안 API로 올림 / MANUAL: HTML을 복사해 직접 기안
    sent_via         VARCHAR(10)   CHECK (sent_via IN ('API', 'MANUAL')),
    drafted_at       TIMESTAMPTZ,
    decided_at       TIMESTAMPTZ,
    decided_by       VARCHAR(100),
    -- 반려·취소 사유
    decided_reason   VARCHAR(1000),
    created_by       VARCHAR(100)  NOT NULL,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_by       VARCHAR(100)  NOT NULL,
    updated_at       TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX idx_wa_evidence_draft_project ON wa_evidence_draft(project_id, draft_id DESC);
CREATE UNIQUE INDEX uq_wa_evidence_draft_no ON wa_evidence_draft(wa_draft_no) WHERE wa_draft_no IS NOT NULL;

CREATE TABLE wa_draft_txn (
    draft_id    BIGINT       NOT NULL REFERENCES wa_evidence_draft(draft_id),
    wa_txn_id   BIGINT       NOT NULL REFERENCES wa_transaction(wa_txn_id),
    sort_order  INT          NOT NULL,
    created_by  VARCHAR(100) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by  VARCHAR(100) NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (draft_id, wa_txn_id)
);
CREATE INDEX idx_wa_draft_txn_txn ON wa_draft_txn(wa_txn_id);

ALTER TABLE wa_transaction ADD COLUMN draft_id BIGINT REFERENCES wa_evidence_draft(draft_id);
CREATE INDEX idx_wa_transaction_draft ON wa_transaction(draft_id) WHERE draft_id IS NOT NULL;

INSERT INTO evidence_type (code, name, default_target, sort_order, aliases, created_by, updated_by) VALUES
    ('WA_EVIDENCE_DOC', '증적 결재 문서', NULL, 80, '증적 기안,증적 결재,카드 증적', 'system', 'system');

-- 이미 생긴 정부사업 WA 집행 항목에도 증적 결재 문서 증빙을 미제출로 넣는다 (C-32)
INSERT INTO evidence_item (project_id, target_type, target_id, evidence_type_id, status, created_by, updated_by)
SELECT p.project_id, 'PAYMENT', p.payment_id, t.evidence_type_id, 'MISSING', 'system', 'system'
  FROM payment p
  JOIN project pr ON pr.project_id = p.project_id AND pr.type = 'GOV'
  CROSS JOIN evidence_type t
 WHERE p.source = 'WA' AND t.code = 'WA_EVIDENCE_DOC'
ON CONFLICT ON CONSTRAINT uq_evidence_item DO NOTHING;

ALTER TABLE audit_log DROP CONSTRAINT ck_audit_log_action;
ALTER TABLE audit_log ADD CONSTRAINT ck_audit_log_action CHECK (action IN (
    'READ', 'WRITE', 'MANAGE', 'DOWNLOAD',
    'ACCESS_REQUESTED', 'ACCESS_APPROVED', 'ACCESS_REJECTED', 'ACCESS_REVOKED', 'ACCESS_EXPIRED',
    'ROLE_CHANGED', 'EXPORT', 'EVIDENCE_TYPE_CHANGED', 'SECURITY_CHANGED', 'AUDIT_VIEWED', 'TEMPLATE_CHANGED',
    'DENIED', 'EHR_SYNC_RUN', 'NOTIFY_RETRY', 'NOTIFY_TEST',
    'LOGIN', 'LOGIN_FAILED', 'LOGOUT', 'WA_DRAFT'));
