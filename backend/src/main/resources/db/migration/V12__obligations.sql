-- =============================================================================
-- V12: 정부사업 의무 일정 (slice-evidence.md §A·§B, 4a)
--
-- obligation   : 명칭·완료일·메모 추가. 상태(PENDING/DONE/OVERDUE)는 저장하지 않고 계산한다
--                (완료일 있음 → 완료, 없고 기한 경과 → 초과). 저장 컬럼 status를 지운다.
--                기존 status='DONE' 행은 실제 완료일을 모르므로 기한을 완료일로 넣고 메모에 남긴다.
-- obligation_reminder : 30·14·7일 전 알림을 의무 일정·단계마다 한 번만 보내기 위한 기록
-- notification.type   : OBLIGATION_DUE 추가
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

ALTER TABLE obligation
    ADD COLUMN title     VARCHAR(300),
    ADD COLUMN done_date DATE,
    ADD COLUMN memo      TEXT;

UPDATE obligation
SET title = CASE type
                WHEN 'REPORT'     THEN '보고'
                WHEN 'SETTLEMENT' THEN '정산'
                WHEN 'OUTCOME'    THEN '성과 보고'
                ELSE '기타'
            END || ' (' || to_char(deadline, 'YYYY-MM-DD') || ')';

UPDATE obligation
SET done_date = deadline,
    memo      = '완료일 미상: V12 이전에 완료로 표시된 항목이라 기한을 완료일로 넣었다'
WHERE status = 'DONE';

ALTER TABLE obligation ALTER COLUMN title SET NOT NULL;
ALTER TABLE obligation DROP COLUMN status;

CREATE INDEX idx_obligation_deadline ON obligation(deadline);

CREATE TABLE obligation_reminder (
    obligation_id BIGINT      NOT NULL REFERENCES obligation(obligation_id) ON DELETE CASCADE,
    days_before   SMALLINT    NOT NULL CHECK (days_before IN (30, 14, 7)),
    sent_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (obligation_id, days_before)
);

SELECT pg_temp.drop_check('notification', 'type');
ALTER TABLE notification
    ADD CONSTRAINT ck_notification_type CHECK (type IN (
        'MEMBER_DEPT_CHANGED', 'PM_REVOKED',
        'MEMBER_ADDED', 'TASK_ASSIGNED', 'ACCESS_REQUESTED', 'ACCESS_DECIDED',
        'MENTIONED', 'COMMENT_ADDED',
        'ISSUE_ASSIGNED', 'WEEKLY_REMINDER',
        'OBLIGATION_DUE'));
