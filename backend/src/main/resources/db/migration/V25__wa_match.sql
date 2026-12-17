-- =============================================================================
-- V25: WA 법인카드 연동 — 매칭·적요·세목·잔액 (docs/plans/slice-wa.md WA-b, 결정 C-15~C-24)
--
-- wa_transaction
--   · 사용 일시(used_at) → 사용일(used_on DATE): SAP 응답은 날짜만 준다 (C-16)
--   · SAP 응답 필드: 통화(KRW만 저장, C-17)·부가세(C-18)·계정과목·SAP 적요(읽기 전용, C-19)
--   · 매칭: 사업·비목, 적요·세목(자유 입력, C-20), 매칭한 사람·시각, 결재완료 뒤 생기는 집행 항목
-- notification.type : WA_TXN_CHANGED (집행 항목이 생긴 거래의 결재 취소·반려, C-24)
-- 타임라인 WA_TXN_MATCHED·WA_TXN_UNMATCHED·WA_MEMO_SAVED는 type에 CHECK가 없어 스키마 변경이 없다.
-- =============================================================================

ALTER TABLE wa_transaction ADD COLUMN used_on DATE;
UPDATE wa_transaction SET used_on = (used_at AT TIME ZONE 'Asia/Seoul')::date;
ALTER TABLE wa_transaction ALTER COLUMN used_on SET NOT NULL;
DROP INDEX idx_wa_transaction_last4;
ALTER TABLE wa_transaction DROP COLUMN used_at;
CREATE INDEX idx_wa_transaction_last4 ON wa_transaction(last4, used_on);

ALTER TABLE wa_transaction
    ADD COLUMN currency        CHAR(3)        NOT NULL DEFAULT 'KRW' CHECK (currency = 'KRW'),
    -- 부가세 (원). 금액(amount)에 포함되는지는 SAP 확인 전 (C-18)
    ADD COLUMN vat_amount      NUMERIC(15, 0),
    ADD COLUMN account_code    VARCHAR(20),
    ADD COLUMN account_name    VARCHAR(100),
    -- SAP 적요 (읽기 전용 참고값). 플랫폼 적요는 summary
    ADD COLUMN sap_summary     VARCHAR(500),
    -- 매칭된 사업·비목 (미매칭이면 null). 비목은 정부사업만 (C-10)
    ADD COLUMN project_id      BIGINT REFERENCES project(project_id),
    ADD COLUMN budget_line_id  BIGINT REFERENCES budget_line(line_id) ON DELETE SET NULL,
    ADD COLUMN summary         VARCHAR(200),
    ADD COLUMN sub_item        VARCHAR(50),
    ADD COLUMN matched_by      VARCHAR(100),
    ADD COLUMN matched_at      TIMESTAMPTZ,
    -- 결재완료 + 매칭이면 생기는 집행 항목 (source = 'WA', 거래 1건 = 집행 항목 1건)
    ADD COLUMN payment_id      BIGINT REFERENCES payment(payment_id) ON DELETE SET NULL;

CREATE INDEX idx_wa_transaction_project ON wa_transaction(project_id) WHERE project_id IS NOT NULL;
CREATE INDEX idx_wa_transaction_line ON wa_transaction(budget_line_id) WHERE budget_line_id IS NOT NULL;
CREATE UNIQUE INDEX uq_wa_transaction_payment ON wa_transaction(payment_id) WHERE payment_id IS NOT NULL;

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

SELECT pg_temp.drop_check('notification', 'type');
ALTER TABLE notification
    ADD CONSTRAINT ck_notification_type CHECK (type IN (
        'MEMBER_DEPT_CHANGED', 'PM_REVOKED',
        'MEMBER_ADDED', 'TASK_ASSIGNED', 'ACCESS_REQUESTED', 'ACCESS_DECIDED',
        'MENTIONED', 'COMMENT_ADDED',
        'ISSUE_ASSIGNED', 'WEEKLY_REMINDER',
        'OBLIGATION_DUE', 'WA_TXN_CHANGED'));
