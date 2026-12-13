-- =============================================================
-- V10: 로드맵 3a 예산 집행 현황 (docs/plans/slice-budget.md §B, §H)
--   payment       : 항목명·결재 문서 번호/링크·출처·비고 추가
--                   상태(status)·시기(timing_type)는 계산 값이라 지운다 (calc-rules §4·§5)
--                   증빙 URL(evidence_url)은 공통 첨부(document_ref, ref_type=PAYMENT)로 옮긴다
--                   집행 주체는 코드(OWN·PARTNER·JOINT·JV)로 정리, NULL = 미지정 (결정 B-4)
--                   실집행일·집행금액은 둘 다 있거나 둘 다 없다
--   base_event    : 사업당 1개 (결정 B-2)
-- timeline_event.type은 CHECK가 없어 새 유형(BASE_EVENT_CHANGED, PAYMENT_*)에 변경이 필요 없다.
-- =============================================================

-- -------------------------
-- payment: 새 컬럼
-- -------------------------
ALTER TABLE payment
    ADD COLUMN name             VARCHAR(300),
    ADD COLUMN approval_doc_no  VARCHAR(100),
    ADD COLUMN approval_doc_url VARCHAR(2000),
    ADD COLUMN source           VARCHAR(10)  NOT NULL DEFAULT 'MANUAL',
    ADD COLUMN memo             TEXT;

ALTER TABLE payment
    ADD CONSTRAINT ck_payment_source CHECK (source IN ('MANUAL', 'WA'));

-- 기존 행의 항목명: 구분 + 계획일 (이름이 없던 데이터)
UPDATE payment
   SET name = CASE pay_type
                  WHEN 'ADVANCE' THEN '선금'
                  WHEN 'INTERIM' THEN '중도금'
                  WHEN 'FINAL'   THEN '잔금'
                  ELSE '기타'
              END || COALESCE(' ' || to_char(planned_date, 'YYYY-MM-DD'), '');

ALTER TABLE payment ALTER COLUMN name SET NOT NULL;

-- -------------------------
-- payment: 증빙 URL → 공통 첨부 (원본 링크만, 업로드 없음. V7 document_link·document_ref)
-- -------------------------
INSERT INTO document_link (project_id, title, doc_type, source, original_url, created_by, updated_by)
SELECT p.project_id, p.name || ' 증빙', 'EVIDENCE', 'URL', p.evidence_url, p.created_by, p.updated_by
  FROM payment p
 WHERE p.evidence_url IS NOT NULL AND btrim(p.evidence_url) <> '';

INSERT INTO document_ref (document_id, ref_type, ref_entity_id, created_by, updated_by)
SELECT DISTINCT ON (p.payment_id) d.document_id, 'PAYMENT', p.payment_id, p.created_by, p.updated_by
  FROM payment p
  JOIN document_link d ON d.project_id = p.project_id
                      AND d.original_url = p.evidence_url
                      AND d.title = p.name || ' 증빙'
 WHERE p.evidence_url IS NOT NULL AND btrim(p.evidence_url) <> ''
 ORDER BY p.payment_id, d.document_id DESC;

-- -------------------------
-- payment: 집행 주체 코드화. 모르는 값은 미지정 + 입력 확인 필요
-- -------------------------
UPDATE payment SET check_flag = TRUE
 WHERE executor_type IS NOT NULL
   AND btrim(executor_type) NOT IN ('자사', '상대사', '양사 공동', '양사공동', '법인', 'OWN', 'PARTNER', 'JOINT', 'JV');

UPDATE payment
   SET executor_type = CASE btrim(executor_type)
                           WHEN '자사'      THEN 'OWN'
                           WHEN 'OWN'       THEN 'OWN'
                           WHEN '상대사'    THEN 'PARTNER'
                           WHEN 'PARTNER'   THEN 'PARTNER'
                           WHEN '양사 공동' THEN 'JOINT'
                           WHEN '양사공동'  THEN 'JOINT'
                           WHEN 'JOINT'     THEN 'JOINT'
                           WHEN '법인'      THEN 'JV'
                           WHEN 'JV'        THEN 'JV'
                           ELSE NULL
                       END;

ALTER TABLE payment ALTER COLUMN executor_type TYPE VARCHAR(10);
ALTER TABLE payment
    ADD CONSTRAINT ck_payment_executor CHECK (executor_type IN ('OWN', 'PARTNER', 'JOINT', 'JV'));

-- -------------------------
-- payment: 실집행일·집행금액 짝 맞추기 (한쪽만 있는 기존 행은 입력 확인 필요로 표시하고 비운다)
-- -------------------------
UPDATE payment SET check_flag = TRUE, actual_date = NULL, actual_amount = NULL
 WHERE (actual_date IS NULL) <> (actual_amount IS NULL);

ALTER TABLE payment
    ADD CONSTRAINT ck_payment_actual_pair CHECK ((actual_date IS NULL) = (actual_amount IS NULL));

-- -------------------------
-- payment: 계산 값·옮긴 값 컬럼 삭제
-- -------------------------
ALTER TABLE payment
    DROP COLUMN status,
    DROP COLUMN timing_type,
    DROP COLUMN evidence_url;

CREATE INDEX idx_payment_project_planned ON payment(project_id, planned_date);
CREATE INDEX idx_payment_budget_line     ON payment(budget_line_id);

-- -------------------------
-- base_event: 사업당 1개 (B-2). 한 사업에 여러 개가 있으면 마이그레이션이 실패한다 (지우지 않는다 → 직접 정리)
-- -------------------------
CREATE UNIQUE INDEX uq_base_event_project ON base_event(project_id);
