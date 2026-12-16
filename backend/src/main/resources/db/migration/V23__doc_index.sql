-- =============================================================================
-- V23: 증적 챗봇 본문 색인 (docs/plans/slice-evidence-qa.md §E, 결정 Q-3·Q-4·Q-5·Q-11, R-2·R-3·R-4)
--
-- doc_index_file  : 사업 NAS 폴더(하위 포함) 파일 1건 = 1행. 색인 대기열을 겸한다 (status = PENDING)
-- doc_index_chunk : 파일 본문 문단(약 500자) + 검색 토큰(tsvector). 파일과 함께 생기고 지워지는 파생 행
--                   → created_* 만 둔다 (CLAUDE.md 감사 컬럼 규칙의 예외, Q-3)
-- 둘 다 언제든 지우고 다시 만들 수 있다. DB 확장은 쓰지 않는다 (tsvector·GIN은 기본 기능)
-- =============================================================================

CREATE TABLE doc_index_file (
    file_id          BIGSERIAL     PRIMARY KEY,
    project_id       BIGINT        NOT NULL REFERENCES project(project_id),
    -- 폴더 등록을 지우면 그 폴더에서 찾은 파일 색인도 함께 지운다
    folder_id        BIGINT        REFERENCES project_folder(folder_id) ON DELETE CASCADE,
    nas_path         VARCHAR(1000) NOT NULL,
    file_name        VARCHAR(300)  NOT NULL,
    size_bytes       BIGINT        NOT NULL,
    modified_at      TIMESTAMPTZ   NOT NULL,
    sha256           CHAR(64),
    status           VARCHAR(20)   NOT NULL DEFAULT 'PENDING'
                     CHECK (status IN ('PENDING', 'INDEXED', 'FAILED', 'SKIPPED')),
    -- SKIPPED 이유: TOO_LARGE(크기 상한), UNSUPPORTED(지원 안 하는 형식), NO_TEXT(본문 없음 — 스캔 문서), FILE_LIMIT(사업당 파일 수 상한)
    skip_reason      VARCHAR(30),
    -- 실패 요약 또는 색인 메모(예: 본문이 상한에서 잘림). 본문은 넣지 않는다
    error            VARCHAR(500),
    -- 파일 단위 금액 민감: 집행 항목·집행 증빙 첨부, 예산 자료 폴더, 파일명 단어 (Q-5 1~3)
    amount_sensitive BOOLEAN       NOT NULL DEFAULT FALSE,
    chunk_count      INT           NOT NULL DEFAULT 0,
    indexer_version  INT           NOT NULL DEFAULT 0,
    indexed_at       TIMESTAMPTZ,
    -- 작업자가 집은 시각. 오래되면(작업자 비정상 종료) 다시 집는다 (R-3)
    claimed_at       TIMESTAMPTZ,
    created_by       VARCHAR(100)  NOT NULL,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_by       VARCHAR(100)  NOT NULL,
    updated_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT uq_doc_index_file_path UNIQUE (project_id, nas_path)
);

CREATE INDEX idx_doc_index_file_status ON doc_index_file(status);
CREATE INDEX idx_doc_index_file_folder ON doc_index_file(folder_id);

CREATE TABLE doc_index_chunk (
    chunk_id         BIGSERIAL     PRIMARY KEY,
    file_id          BIGINT        NOT NULL REFERENCES doc_index_file(file_id) ON DELETE CASCADE,
    project_id       BIGINT        NOT NULL REFERENCES project(project_id),
    seq              INT           NOT NULL,
    locator          VARCHAR(100),                 -- 'p.3', '시트 집행내역', '슬라이드 2'
    content          TEXT          NOT NULL,       -- 최대 500자 (화면에 그대로 보이는 크기)
    tokens           TSVECTOR      NOT NULL,       -- 앱에서 만든 한글 2글자·영문·숫자 토큰 (Q-11)
    -- 문단 안에 금액 형식이 있음 (Q-5 4). 파일 단위 표시와 OR로 본다
    amount_sensitive BOOLEAN       NOT NULL DEFAULT FALSE,
    created_by       VARCHAR(100)  NOT NULL,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE INDEX idx_doc_index_chunk_tokens  ON doc_index_chunk USING gin(tokens);
CREATE INDEX idx_doc_index_chunk_project ON doc_index_chunk(project_id);
CREATE INDEX idx_doc_index_chunk_file    ON doc_index_chunk(file_id);

-- PM이 표시하는 "예산 자료 폴더": 아래 파일은 금액 민감 (Q-5 2)
ALTER TABLE project_folder ADD COLUMN amount_sensitive BOOLEAN NOT NULL DEFAULT FALSE;

-- 증빙 유형 별칭(챗봇 동의어, 쉼표 구분). 관리 화면·API는 Q-b (Q-12, R-4)
ALTER TABLE evidence_type ADD COLUMN aliases VARCHAR(500);

UPDATE evidence_type SET aliases = '세계,계산서,전자세금계산서', updated_by = 'system', updated_at = now() WHERE code = 'TAX_INVOICE';
UPDATE evidence_type SET aliases = '명세서,거래명세표',          updated_by = 'system', updated_at = now() WHERE code = 'STATEMENT';
UPDATE evidence_type SET aliases = '검수확인서,검수보고서',      updated_by = 'system', updated_at = now() WHERE code = 'INSPECTION';
UPDATE evidence_type SET aliases = '결과보고,최종보고서',        updated_by = 'system', updated_at = now() WHERE code = 'RESULT_REPORT';
UPDATE evidence_type SET aliases = '회의 기록,회의결과',         updated_by = 'system', updated_at = now() WHERE code = 'MINUTES';
UPDATE evidence_type SET aliases = '견적,견적서류',              updated_by = 'system', updated_at = now() WHERE code = 'QUOTE';
UPDATE evidence_type SET aliases = '계약,계약서류',              updated_by = 'system', updated_at = now() WHERE code = 'CONTRACT';
