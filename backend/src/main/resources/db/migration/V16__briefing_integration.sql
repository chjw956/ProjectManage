-- =============================================================================
-- V16: 온보딩 브리핑 고정본 + 연동 등록 재전송 안전 (slice-integration.md §C·§D·§E, 결정 I-4·I-7)
--
-- project_briefing             : PM이 검수해 고정한 브리핑 (그 시점 JSON + 메모). 이력은 지우지 않는다
-- timeline_event.external_ref  : 연동으로 들어온 기록의 외부 ID. 같은 사업·같은 외부 ID는 한 번만
-- =============================================================================

CREATE TABLE project_briefing (
    briefing_id  BIGSERIAL    PRIMARY KEY,
    project_id   BIGINT       NOT NULL REFERENCES project(project_id),
    snapshot     JSONB        NOT NULL,
    note         TEXT,
    pinned_by    BIGINT       NOT NULL REFERENCES app_user(user_id),
    pinned_at    TIMESTAMPTZ  NOT NULL,
    created_by   VARCHAR(100) NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by   VARCHAR(100) NOT NULL,
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_project_briefing_project ON project_briefing (project_id, pinned_at DESC);

ALTER TABLE timeline_event ADD COLUMN external_ref VARCHAR(100);

CREATE UNIQUE INDEX uq_timeline_event_external
    ON timeline_event (project_id, external_ref) WHERE external_ref IS NOT NULL;
