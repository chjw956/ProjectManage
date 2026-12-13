-- =============================================================================
-- V11: 정부사업 협약·비목 (slice-budget.md §D·§E, 3b)
--
-- budget_line.spent : 비목 집행액은 연결된 집행 항목(payment.budget_line_id)에서 조회 시 계산한다
--                     (CLAUDE.md "집계 값은 저장하지 않는다"). 저장 컬럼을 지운다.
-- budget_line.evidence_status : 증빙 상태도 계산 값이지만 증빙 체크리스트(4단계)에서 함께 정리한다. 지금은 쓰지 않는다.
-- payment.budget_line_id FK는 V1에 있다. 새 타임라인 유형 GRANT_CHANGED·BUDGET_CHANGED는
-- timeline_event.type에 CHECK가 없어 스키마 변경이 필요 없다.
-- =============================================================================

ALTER TABLE budget_line DROP COLUMN spent;
