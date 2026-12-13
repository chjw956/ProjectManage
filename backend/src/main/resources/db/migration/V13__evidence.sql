-- =============================================================================
-- V13: 증빙 체크리스트 (slice-evidence.md §C·§D·§E·§F, 4b)
--
-- evidence_type : 증빙 유형 코드표. PMO가 관리하고 지우지 않고 끈다(active). default_target이 있으면
--                 그 대상(집행 항목·의무 일정)을 등록할 때 "미제출"로 자동 추가한다 (결정 V-3)
-- evidence_item : 대상(PAYMENT·OBLIGATION + ID)마다 필요한 증빙 1건. 상태는 사람이 바꾸는 값(미제출·제출·확인완료·해당없음),
--                 "누락"은 저장하지 않고 계산한다 (EvidenceCalculator)
-- 파일          : 공통 첨부(document_ref, ref_type = EVIDENCE). 업로드 없이 NAS·URL 링크만
-- budget_line.evidence_status : 계산 값이므로 지운다 (비목별 누락은 체크리스트에서 계산)
-- audit_log.action : 정산용 내보내기(EXPORT), 유형 변경(EVIDENCE_TYPE_CHANGED)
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

CREATE TABLE evidence_type (
    evidence_type_id BIGSERIAL    PRIMARY KEY,
    code             VARCHAR(50)  NOT NULL UNIQUE,
    name             VARCHAR(100) NOT NULL,
    default_target   VARCHAR(20)  CHECK (default_target IN ('PAYMENT', 'OBLIGATION')),
    sort_order       INT          NOT NULL DEFAULT 0,
    active           BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by       VARCHAR(100) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by       VARCHAR(100) NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- 기본 코드 (실제 사업 정보 아님. PMO가 화면에서 고치고 더한다)
INSERT INTO evidence_type (code, name, default_target, sort_order, created_by, updated_by) VALUES
    ('TAX_INVOICE',   '세금계산서', 'PAYMENT',    10, 'system', 'system'),
    ('STATEMENT',     '거래명세서', 'PAYMENT',    20, 'system', 'system'),
    ('INSPECTION',    '검수조서',   'PAYMENT',    30, 'system', 'system'),
    ('RESULT_REPORT', '결과보고서', 'OBLIGATION', 40, 'system', 'system'),
    ('MINUTES',       '회의록',     'OBLIGATION', 50, 'system', 'system'),
    ('QUOTE',         '견적서',     NULL,         60, 'system', 'system'),
    ('CONTRACT',      '계약서',     NULL,         70, 'system', 'system');

CREATE TABLE evidence_item (
    evidence_item_id BIGSERIAL    PRIMARY KEY,
    project_id       BIGINT       NOT NULL REFERENCES project(project_id),
    target_type      VARCHAR(20)  NOT NULL CHECK (target_type IN ('PAYMENT', 'OBLIGATION')),
    target_id        BIGINT       NOT NULL,
    evidence_type_id BIGINT       NOT NULL REFERENCES evidence_type(evidence_type_id),
    status           VARCHAR(20)  NOT NULL DEFAULT 'MISSING'
                                  CHECK (status IN ('MISSING', 'SUBMITTED', 'CONFIRMED', 'NOT_APPLICABLE')),
    na_reason        TEXT,
    confirmed_by     BIGINT       REFERENCES app_user(user_id),
    confirmed_at     TIMESTAMPTZ,
    created_by       VARCHAR(100) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by       VARCHAR(100) NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_evidence_item UNIQUE (target_type, target_id, evidence_type_id)
);
CREATE INDEX idx_evidence_item_project ON evidence_item(project_id);

ALTER TABLE budget_line DROP COLUMN evidence_status;

SELECT pg_temp.drop_check('document_ref', 'ref_type');
ALTER TABLE document_ref ADD CONSTRAINT ck_document_ref_type
    CHECK (ref_type IN ('PROJECT', 'EVENT', 'DECISION', 'TASK', 'ISSUE', 'COMMENT', 'PAYMENT', 'OBLIGATION', 'EVIDENCE'));

SELECT pg_temp.drop_check('audit_log', 'action');
ALTER TABLE audit_log ADD CONSTRAINT ck_audit_log_action CHECK (action IN (
    'READ', 'WRITE', 'MANAGE', 'DOWNLOAD',
    'ACCESS_REQUESTED', 'ACCESS_APPROVED', 'ACCESS_REJECTED', 'ACCESS_REVOKED',
    'ROLE_CHANGED', 'EXPORT', 'EVIDENCE_TYPE_CHANGED'));
