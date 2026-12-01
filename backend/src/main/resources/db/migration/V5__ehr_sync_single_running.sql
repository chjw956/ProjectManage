-- =============================================================
-- V5: e-HR 동기화 동시 실행 차단
-- 배치(02:00)와 관리자 수동 실행이 동시에 들어와도 RUNNING은 1건만 존재할 수 있다.
-- 애플리케이션은 6시간이 지난 RUNNING을 먼저 FAILED로 정리한 뒤 새 실행을 넣는다.
-- =============================================================

-- 인덱스 생성 전에 남아 있는 RUNNING을 정리한다 (비정상 종료로 남은 행)
UPDATE ehr_sync_run
   SET status = 'FAILED',
       finished_at = now(),
       message = COALESCE(message || ' / ', '') || 'V5 마이그레이션: 비정상 종료로 정리',
       updated_by = 'system',
       updated_at = now()
 WHERE status = 'RUNNING';

CREATE UNIQUE INDEX uq_ehr_sync_run_single_running
    ON ehr_sync_run (status)
    WHERE status = 'RUNNING';
