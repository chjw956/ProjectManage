-- =============================================================
-- V7: 로드맵 2단계 2a "업무 카드·칸반·댓글" (docs/plans/slice-collab-work.md §A, §C, §H)
--   task            : 상태 REVIEW 추가, 저장 상태 DELAYED 제거(지연은 계산), 우선순위
--   timeline_event  : 중요도 기준 정리 (0 잦은 진행, 1 일반 변경, 2 주요 사건)
--   comment, comment_mention, watcher : 공통 댓글·멘션·관찰자 (대상 유형 + 대상 ID + 사업 ID)
--   document_link/ref : 첨부(NAS·URL 링크)를 Task·이슈·결정·댓글에 연결
--   notification    : MENTIONED, COMMENT_ADDED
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

-- -------------------------
-- task: 상태 흐름 PENDING → IN_PROGRESS → REVIEW → DONE, 우선순위
-- 지연은 TaskCalculator.isDelayed로 계산하므로 저장 상태 DELAYED는 진행중으로 옮긴다
-- -------------------------
SELECT pg_temp.drop_check('task', 'status');
UPDATE task SET status = 'IN_PROGRESS', updated_by = 'system', updated_at = now() WHERE status = 'DELAYED';
ALTER TABLE task ADD CONSTRAINT ck_task_status CHECK (status IN ('PENDING', 'IN_PROGRESS', 'REVIEW', 'DONE'));

ALTER TABLE task ADD COLUMN priority VARCHAR(10) CHECK (priority IN ('HIGH', 'MID', 'LOW'));

-- -------------------------
-- 타임라인 중요도: 지금까지 0은 모두 HistoryRecorder 기본값(일반 변경)이었다 → 1
-- (시드 이벤트는 R 마이그레이션이 다시 넣는다)
-- -------------------------
UPDATE timeline_event SET importance = 1 WHERE importance = 0;
CREATE INDEX idx_timeline_event_importance ON timeline_event(project_id, importance, event_date DESC);

-- -------------------------
-- 공통 댓글 (대상은 외래 키로 묶을 수 없으므로 project_id를 함께 저장해 권한·목록을 한 번에 처리)
-- -------------------------
CREATE TABLE comment (
    comment_id        BIGSERIAL    PRIMARY KEY,
    project_id        BIGINT       NOT NULL REFERENCES project(project_id),
    target_type       VARCHAR(20)  NOT NULL CHECK (target_type IN ('TASK', 'ISSUE', 'DECISION', 'PAYMENT', 'OBLIGATION')),
    target_id         BIGINT       NOT NULL,
    parent_comment_id BIGINT       REFERENCES comment(comment_id),
    author_user_id    BIGINT       NOT NULL REFERENCES app_user(user_id),
    body              TEXT         NOT NULL,
    edited_at         TIMESTAMPTZ,
    deleted_at        TIMESTAMPTZ,
    created_by        VARCHAR(100) NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by        VARCHAR(100) NOT NULL,
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_comment_target  ON comment(target_type, target_id, created_at);
CREATE INDEX idx_comment_project ON comment(project_id);
CREATE INDEX idx_comment_parent  ON comment(parent_comment_id);
CREATE INDEX idx_comment_author  ON comment(author_user_id);

CREATE TABLE comment_mention (
    comment_id BIGINT       NOT NULL REFERENCES comment(comment_id),
    user_id    BIGINT       NOT NULL REFERENCES app_user(user_id),
    created_by VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by VARCHAR(100) NOT NULL,
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (comment_id, user_id)
);

CREATE INDEX idx_comment_mention_user ON comment_mention(user_id);

-- -------------------------
-- 관찰자 (담당자·댓글 작성자·멘션된 사람은 자동 등록)
-- -------------------------
CREATE TABLE watcher (
    project_id  BIGINT       NOT NULL REFERENCES project(project_id),
    target_type VARCHAR(20)  NOT NULL CHECK (target_type IN ('TASK', 'ISSUE', 'DECISION', 'PAYMENT', 'OBLIGATION')),
    target_id   BIGINT       NOT NULL,
    user_id     BIGINT       NOT NULL REFERENCES app_user(user_id),
    created_by  VARCHAR(100) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by  VARCHAR(100) NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (target_type, target_id, user_id)
);

CREATE INDEX idx_watcher_user    ON watcher(user_id);
CREATE INDEX idx_watcher_project ON watcher(project_id);

-- -------------------------
-- 첨부: 문서 링크 확장 (원본은 링크만 저장, 업로드 없음)
-- original_url = URL 또는 NAS 전체 경로 (source로 구분). NAS 파일 키(메모리 키)는 저장하지 않는다
-- -------------------------
ALTER TABLE document_link
    ADD COLUMN project_id BIGINT REFERENCES project(project_id),
    ADD COLUMN source     VARCHAR(10) NOT NULL DEFAULT 'URL' CHECK (source IN ('NAS', 'URL'));
CREATE INDEX idx_document_link_project ON document_link(project_id);

SELECT pg_temp.drop_check('document_ref', 'ref_type');
ALTER TABLE document_ref ADD CONSTRAINT ck_document_ref_type
    CHECK (ref_type IN ('PROJECT', 'EVENT', 'DECISION', 'TASK', 'ISSUE', 'COMMENT', 'PAYMENT', 'OBLIGATION'));
CREATE INDEX idx_document_ref_target ON document_ref(ref_type, ref_entity_id);

-- -------------------------
-- 알림 유형
-- -------------------------
SELECT pg_temp.drop_check('notification', 'type');
ALTER TABLE notification
    ADD CONSTRAINT ck_notification_type CHECK (type IN (
        'MEMBER_DEPT_CHANGED', 'PM_REVOKED',
        'MEMBER_ADDED', 'TASK_ASSIGNED', 'ACCESS_REQUESTED', 'ACCESS_DECIDED',
        'MENTIONED', 'COMMENT_ADDED'));
