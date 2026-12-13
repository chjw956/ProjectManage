-- =============================================================================
-- V15: 사업 템플릿 5b (slice-admin.md §E, 결정 A-7·A-8, 설계 D-8)
--
-- project_template       : 템플릿 (PMO 관리). 사업 유형별, 기본 기간(개월)
-- template_item          : 표준 공정·Task·마일스톤·의무 일정·비목.
--                          날짜는 기준점(START 협약 시작일 / END 협약 종료일) + 오프셋(일)로 둔다
-- template_item_evidence : 의무 일정 항목에 추가로 넣을 증빙 유형 (A-7, 기본 증빙 규칙에 더한다)
-- audit_log.action       : TEMPLATE_CHANGED
--
-- 적용하면 실제 행을 복사해 만든다. 템플릿을 고쳐도 이미 만든 사업은 그대로다.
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

CREATE TABLE project_template (
    template_id    BIGSERIAL    PRIMARY KEY,
    name           VARCHAR(200) NOT NULL,
    project_type   VARCHAR(20)  NOT NULL CHECK (project_type IN ('INTERNAL', 'GOV')),
    description    TEXT,
    default_months INT          NOT NULL DEFAULT 12 CHECK (default_months BETWEEN 1 AND 120),
    active         BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by     VARCHAR(100) NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by     VARCHAR(100) NOT NULL,
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE template_item (
    item_id         BIGSERIAL    PRIMARY KEY,
    template_id     BIGINT       NOT NULL REFERENCES project_template(template_id) ON DELETE CASCADE,
    kind            VARCHAR(20)  NOT NULL CHECK (kind IN ('PROCESS', 'TASK', 'MILESTONE', 'OBLIGATION', 'BUDGET_LINE')),
    parent_item_id  BIGINT       REFERENCES template_item(item_id) ON DELETE CASCADE,
    name            VARCHAR(200) NOT NULL,
    dept            VARCHAR(100),
    anchor          VARCHAR(10)  NOT NULL DEFAULT 'START' CHECK (anchor IN ('START', 'END')),
    start_offset    INT,
    end_offset      INT,
    milestone_type  VARCHAR(20),
    obligation_type VARCHAR(20)  CHECK (obligation_type IN ('REPORT', 'SETTLEMENT', 'OUTCOME', 'OTHER')),
    sort_order      INT          NOT NULL DEFAULT 0,
    created_by      VARCHAR(100) NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by      VARCHAR(100) NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK ((kind = 'TASK') = (parent_item_id IS NOT NULL))
);
CREATE INDEX idx_template_item_template ON template_item(template_id, sort_order);

CREATE TABLE template_item_evidence (
    item_id          BIGINT NOT NULL REFERENCES template_item(item_id) ON DELETE CASCADE,
    evidence_type_id BIGINT NOT NULL REFERENCES evidence_type(evidence_type_id),
    PRIMARY KEY (item_id, evidence_type_id)
);

SELECT pg_temp.drop_check('audit_log', 'action');
ALTER TABLE audit_log ADD CONSTRAINT ck_audit_log_action CHECK (action IN (
    'READ', 'WRITE', 'MANAGE', 'DOWNLOAD',
    'ACCESS_REQUESTED', 'ACCESS_APPROVED', 'ACCESS_REJECTED', 'ACCESS_REVOKED',
    'ROLE_CHANGED', 'EXPORT', 'EVIDENCE_TYPE_CHANGED', 'SECURITY_CHANGED', 'AUDIT_VIEWED', 'TEMPLATE_CHANGED'));
