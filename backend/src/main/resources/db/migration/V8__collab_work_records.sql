-- =============================================================
-- V8: 로드맵 2단계 2b "기록 화면" (docs/plans/slice-collab-work.md §D~G, §H)
--   issue          : 담당자 사용자, 해결 내용·해결일 (해결 시 해결 내용 필수, S2-8)
--   decision       : 결정자 사용자, 영향 범위, 폐기 사유
--   weekly_update  : 작성자 사용자, 사업·주차당 1건
--   notification   : ISSUE_ASSIGNED, WEEKLY_REMINDER
-- =============================================================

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

-- 이슈
ALTER TABLE issue
    ADD COLUMN assignee_user_id BIGINT REFERENCES app_user(user_id),
    ADD COLUMN resolution       TEXT,
    ADD COLUMN resolved_at      DATE;
CREATE INDEX idx_issue_assignee_user ON issue(assignee_user_id);

-- 결정
ALTER TABLE decision
    ADD COLUMN decider_user_id  BIGINT REFERENCES app_user(user_id),
    ADD COLUMN impact           TEXT,
    ADD COLUMN discarded_reason TEXT;
CREATE INDEX idx_decision_successor ON decision(successor_id);
CREATE INDEX idx_decision_event     ON decision(event_id);

-- 주간 업데이트: 사업·주차당 1건 (week_no = ISO 주차, 예: 2026-W49)
ALTER TABLE weekly_update ADD COLUMN author_user_id BIGINT REFERENCES app_user(user_id);
ALTER TABLE weekly_update ALTER COLUMN status_change TYPE VARCHAR(200);  -- V1의 20자는 메모로 쓰기에 짧다
ALTER TABLE weekly_update ADD CONSTRAINT uq_weekly_update_project_week UNIQUE (project_id, week_no);
CREATE INDEX idx_weekly_update_week ON weekly_update(week_no);

-- 알림 유형
SELECT pg_temp.drop_check('notification', 'type');
ALTER TABLE notification
    ADD CONSTRAINT ck_notification_type CHECK (type IN (
        'MEMBER_DEPT_CHANGED', 'PM_REVOKED',
        'MEMBER_ADDED', 'TASK_ASSIGNED', 'ACCESS_REQUESTED', 'ACCESS_DECIDED',
        'MENTIONED', 'COMMENT_ADDED',
        'ISSUE_ASSIGNED', 'WEEKLY_REMINDER'));
