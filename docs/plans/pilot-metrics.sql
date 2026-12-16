-- =============================================================================
-- ProjTrack 파일럿 지표 (pilot-prep.md §7, §10 D-4) — 조회 전용
--
-- 실행 (조회 전용 계정 projtrack_readonly, deploy/db/roles.sql.example):
--   psql -U projtrack_readonly -d projtrack \
--        -v pilot_start=2027-01-04 -v pilot_end=2027-02-12 -v pilot_ids=11,12,13,14 \
--        -f docs/plans/pilot-metrics.sql
--
--   pilot_start / pilot_end : 파일럿 운영 기간 (날짜 포함). 진행 중이면 pilot_end에 종료 예정일을 넣는다
--   pilot_ids               : 파일럿 대상 사업 ID (쉼표로 구분, 공백 없이)
--
-- psql이 아닌 도구(DBeaver 등)에서는 :'pilot_start' · :'pilot_end' · :'pilot_ids' 세 토큰을
-- 모두 찾아 바꾸기로 '2027-01-04' 같은 값으로 바꾸고, 쿼리 하나씩 실행한다.
--
-- 원칙
--   - SELECT만 있다. 전체를 READ ONLY 트랜잭션으로 열고 끝에서 ROLLBACK한다.
--   - 날짜는 앱과 같이 Asia/Seoul 기준이다 (DB 세션 시간대와 무관).
--   - 상태·지연은 앱 규칙대로 계산한다 (저장 값 없음, CLAUDE.md 원칙 3).
--   - 설문 지표(중간 투입자 파악 시간, 보고 취합 시간, 만족도)는 여기 없다.
-- =============================================================================

\set ON_ERROR_STOP on
\if :{?pilot_start}
\else
  \echo '사용법: psql -v pilot_start=YYYY-MM-DD -v pilot_end=YYYY-MM-DD -v pilot_ids=1,2,3 -f pilot-metrics.sql'
  \quit
\endif
\if :{?pilot_end}
\else
  \echo 'pilot_end 가 없습니다.'
  \quit
\endif
\if :{?pilot_ids}
\else
  \echo 'pilot_ids 가 없습니다.'
  \quit
\endif

BEGIN READ ONLY;

-- -----------------------------------------------------------------------------
-- Q0. 게이트 요약 (pilot-prep §1)
--   주간 업데이트 누적 작성률 ≥ 80%  그리고  모든 사업이 결정·이슈를 각각 3건 이상 등록
--   작성률은 금요일이 지난 주만 센다 (이번 주는 아직 작성 기한 전)
-- -----------------------------------------------------------------------------
\echo '== Q0. 게이트 요약 =='
WITH params AS (
    SELECT :'pilot_start'::date AS d_start, :'pilot_end'::date AS d_end,
           string_to_array(:'pilot_ids', ',')::bigint[] AS ids,
           (now() AT TIME ZONE 'Asia/Seoul')::date AS today
),
weeks AS (
    SELECT w::date AS monday, w::date + 4 AS friday, to_char(w, 'IYYY-"W"IW') AS week_no
      FROM params, generate_series(date_trunc('week', d_start), d_end, interval '7 days') AS w
),
targets AS (
    SELECT wk.week_no, p.project_id
      FROM weeks wk, params, project p
     WHERE p.project_id = ANY (params.ids)
       AND wk.friday < params.today
       AND (p.end_date   IS NULL OR p.end_date   >= wk.monday)
       AND (p.start_date IS NULL OR p.start_date <= wk.friday)
       AND (p.archived_at IS NULL OR (p.archived_at AT TIME ZONE 'Asia/Seoul')::date > wk.friday)
),
weekly AS (
    SELECT count(*) AS target_cnt, count(u.update_id) AS submitted_cnt
      FROM targets t
      LEFT JOIN weekly_update u ON u.project_id = t.project_id AND u.week_no = t.week_no
),
records AS (
    SELECT p.project_id,
           (SELECT count(*) FROM decision d
             WHERE d.project_id = p.project_id
               AND (d.created_at AT TIME ZONE 'Asia/Seoul')::date BETWEEN params.d_start AND params.d_end
               AND d.decision_date >= params.d_start) AS decisions,
           (SELECT count(*) FROM issue i
             WHERE i.project_id = p.project_id
               AND (i.created_at AT TIME ZONE 'Asia/Seoul')::date BETWEEN params.d_start AND params.d_end) AS issues
      FROM params, project p
     WHERE p.project_id = ANY (params.ids)
)
SELECT w.submitted_cnt || ' / ' || w.target_cnt                                  AS "주간 작성 / 대상 (지난 주까지)",
       round(100.0 * w.submitted_cnt / nullif(w.target_cnt, 0), 1)                AS "누적 작성률 %",
       (SELECT count(*) FROM records WHERE decisions >= 3 AND issues >= 3)
           || ' / ' || (SELECT count(*) FROM records)                             AS "결정·이슈 3건 이상 사업",
       CASE WHEN w.target_cnt = 0 THEN '판정 불가 (지난 주 없음)'
            WHEN 100.0 * w.submitted_cnt / w.target_cnt >= 80
             AND NOT EXISTS (SELECT 1 FROM records WHERE decisions < 3 OR issues < 3)
            THEN '통과' ELSE '미달' END                                            AS "게이트"
  FROM weekly w;

-- -----------------------------------------------------------------------------
-- Q1. 주간 업데이트 작성률 (매주)
--   대상 = 그 주(월~금)에 기간이 겹치는 파일럿 사업, 그 주 금요일까지 보관되지 않은 것.
--          시작·종료일이 비어 있으면 포함 (WeeklyReportService.inWeek와 같은 규칙)
--   작성 = weekly_update(project_id, week_no) 행이 있음. 주차는 ISO 주차 '2026-W05'
--   앱 주간 보고서 화면의 "작성 n건 / 대상 m건"과 같은 값이어야 한다 (보관 사업은 지금 기준으로 빠지는 점만 다름)
-- -----------------------------------------------------------------------------
\echo '== Q1-a. 주별 작성률 =='
WITH params AS (
    SELECT :'pilot_start'::date AS d_start, :'pilot_end'::date AS d_end,
           string_to_array(:'pilot_ids', ',')::bigint[] AS ids,
           (now() AT TIME ZONE 'Asia/Seoul')::date AS today
),
weeks AS (
    SELECT w::date AS monday, w::date + 4 AS friday, to_char(w, 'IYYY-"W"IW') AS week_no
      FROM params, generate_series(date_trunc('week', d_start), d_end, interval '7 days') AS w
),
targets AS (
    SELECT wk.week_no, wk.monday, wk.friday, p.project_id
      FROM weeks wk, params, project p
     WHERE p.project_id = ANY (params.ids)
       AND (p.end_date   IS NULL OR p.end_date   >= wk.monday)
       AND (p.start_date IS NULL OR p.start_date <= wk.friday)
       AND (p.archived_at IS NULL OR (p.archived_at AT TIME ZONE 'Asia/Seoul')::date > wk.friday)
)
SELECT wk.week_no                                                    AS "주차",
       wk.monday                                                     AS "월요일",
       count(t.project_id)                                           AS "대상",
       count(u.update_id)                                            AS "작성",
       round(100.0 * count(u.update_id) / nullif(count(t.project_id), 0), 1) AS "작성률 %",
       CASE WHEN wk.friday >= params.today THEN '작성 기간 중' ELSE '' END AS "비고"
  FROM weeks wk
  CROSS JOIN params
  LEFT JOIN targets t       ON t.week_no = wk.week_no
  LEFT JOIN weekly_update u ON u.project_id = t.project_id AND u.week_no = t.week_no
 GROUP BY wk.week_no, wk.monday, wk.friday, params.today
 ORDER BY wk.monday;

\echo '== Q1-b. 사업 × 주차 (O 작성 / X 미작성 / - 대상 아님) =='
WITH params AS (
    SELECT :'pilot_start'::date AS d_start, :'pilot_end'::date AS d_end,
           string_to_array(:'pilot_ids', ',')::bigint[] AS ids
),
weeks AS (
    SELECT w::date AS monday, w::date + 4 AS friday, to_char(w, 'IYYY-"W"IW') AS week_no
      FROM params, generate_series(date_trunc('week', d_start), d_end, interval '7 days') AS w
)
SELECT p.project_id AS "사업 ID",
       p.name       AS "사업명",
       string_agg(
           wk.week_no || ' ' ||
           CASE WHEN NOT ((p.end_date   IS NULL OR p.end_date   >= wk.monday)
                      AND (p.start_date IS NULL OR p.start_date <= wk.friday)
                      AND (p.archived_at IS NULL OR (p.archived_at AT TIME ZONE 'Asia/Seoul')::date > wk.friday))
                THEN '-'
                WHEN u.update_id IS NOT NULL THEN 'O'
                ELSE 'X' END,
           '  ' ORDER BY wk.monday) AS "주차별"
  FROM params
  JOIN project p ON p.project_id = ANY (params.ids)
  CROSS JOIN weeks wk
  LEFT JOIN weekly_update u ON u.project_id = p.project_id AND u.week_no = wk.week_no
 GROUP BY p.project_id, p.name
 ORDER BY p.project_id;

-- -----------------------------------------------------------------------------
-- Q2. 14일 이상 미갱신 사업 (매주)
--   마지막 활동 = 타임라인 이벤트(카드 이동 포함 모든 중요도)의 가장 늦은 날짜.
--   14일 이상 지나면 미갱신 (ProjectStatusCalculator와 같은 규칙). 이벤트가 하나도 없으면 판정하지 않는다
-- -----------------------------------------------------------------------------
\echo '== Q2. 미갱신 =='
WITH params AS (
    SELECT string_to_array(:'pilot_ids', ',')::bigint[] AS ids,
           (now() AT TIME ZONE 'Asia/Seoul')::date AS today
)
SELECT p.project_id                           AS "사업 ID",
       p.name                                 AS "사업명",
       last.d                                 AS "마지막 활동일",
       params.today - last.d                  AS "지난 일수",
       CASE WHEN params.today - last.d >= 14 THEN '미갱신' ELSE '' END AS "판정",
       CASE WHEN p.archived_at IS NOT NULL THEN '보관됨' ELSE '' END   AS "비고"
  FROM params
  JOIN project p ON p.project_id = ANY (params.ids)
  LEFT JOIN LATERAL (SELECT max(e.event_date) AS d FROM timeline_event e WHERE e.project_id = p.project_id) last ON true
 ORDER BY params.today - last.d DESC NULLS LAST, p.project_id;

-- -----------------------------------------------------------------------------
-- Q3. 사업당 결정·이슈 기록 (2주마다, 목표 각 3건 이상)
--   파일럿 기간에 등록(created_at)된 건을 센다.
--   결정 일자가 파일럿 시작 전인 결정은 과거 이력 입력분(P-7)으로 따로 보이고 게이트에는 넣지 않는다.
--   결정 "변경"은 새 결정 1건으로 센다 (상태별 칸은 지금 상태)
-- -----------------------------------------------------------------------------
\echo '== Q3. 결정·이슈 =='
WITH params AS (
    SELECT :'pilot_start'::date AS d_start, :'pilot_end'::date AS d_end,
           string_to_array(:'pilot_ids', ',')::bigint[] AS ids
),
d AS (
    SELECT d.project_id,
           count(*) FILTER (WHERE d.decision_date >= params.d_start)                          AS cnt,
           count(*) FILTER (WHERE d.decision_date >= params.d_start AND d.status = 'VALID')     AS valid,
           count(*) FILTER (WHERE d.decision_date >= params.d_start AND d.status = 'CHANGED')   AS changed,
           count(*) FILTER (WHERE d.decision_date >= params.d_start AND d.status = 'DISCARDED') AS discarded,
           count(*) FILTER (WHERE d.decision_date <  params.d_start)                          AS backfill
      FROM decision d, params
     WHERE d.project_id = ANY (params.ids)
       AND (d.created_at AT TIME ZONE 'Asia/Seoul')::date BETWEEN params.d_start AND params.d_end
     GROUP BY d.project_id
),
i AS (
    SELECT i.project_id,
           count(*)                                    AS cnt,
           count(*) FILTER (WHERE i.status <> 'CLOSED') AS open,
           count(*) FILTER (WHERE i.status =  'CLOSED') AS closed,
           count(*) FILTER (WHERE i.grade  =  'HIGH')   AS high
      FROM issue i, params
     WHERE i.project_id = ANY (params.ids)
       AND (i.created_at AT TIME ZONE 'Asia/Seoul')::date BETWEEN params.d_start AND params.d_end
     GROUP BY i.project_id
)
SELECT p.project_id                 AS "사업 ID",
       p.name                       AS "사업명",
       coalesce(d.cnt, 0)           AS "결정",
       coalesce(d.valid, 0)         AS "유효",
       coalesce(d.changed, 0)       AS "변경됨",
       coalesce(d.discarded, 0)     AS "폐기",
       coalesce(d.backfill, 0)      AS "과거 이력 입력",
       coalesce(i.cnt, 0)           AS "이슈",
       coalesce(i.open, 0)          AS "해결 전",
       coalesce(i.closed, 0)        AS "해결",
       coalesce(i.high, 0)          AS "상급",
       CASE WHEN coalesce(d.cnt, 0) >= 3 AND coalesce(i.cnt, 0) >= 3 THEN '달성' ELSE '미달' END AS "목표(각 3건)"
  FROM params
  JOIN project p ON p.project_id = ANY (params.ids)
  LEFT JOIN d ON d.project_id = p.project_id
  LEFT JOIN i ON i.project_id = p.project_id
 ORDER BY p.project_id;

-- -----------------------------------------------------------------------------
-- Q4. 업무 카드 사용 (2주마다, 목표 참여자 70%)
--   대상 = 파일럿 기간에 한 번이라도 활성인 PM·참여자(MEMBER) 중 지금 재직자.
--          승인권자·외부는 댓글 권한만 있어 뺀다 (결정 M-3). 한 사람이 PM·참여 두 행이면 한 번
--   사용 = 기간 안에 그 사업에서 업무 카드 상태를 바꿈(STATUS_CHANGED, ref TASK) 또는 댓글을 씀(지운 댓글 포함)
--   타임라인 작성자는 로그인 계정이다. 시드·초기 데이터는 표시 이름인 것이 있어 둘 다 맞춘다
-- -----------------------------------------------------------------------------
\echo '== Q4-a. 업무 카드 사용률 =='
WITH params AS (
    SELECT :'pilot_start'::date AS d_start, :'pilot_end'::date AS d_end,
           string_to_array(:'pilot_ids', ',')::bigint[] AS ids
),
members AS (
    SELECT DISTINCT m.project_id, u.user_id, u.username, u.display_name
      FROM params
      JOIN project_member m ON m.project_id = ANY (params.ids)
      JOIN app_user u       ON u.user_id = m.user_id
     WHERE m.role IN ('PM', 'MEMBER')
       AND u.employment_status = 'ACTIVE'
       AND m.joined_at <= params.d_end
       AND (m.left_at IS NULL OR m.left_at > params.d_start)
),
usage AS (
    SELECT mb.project_id, mb.user_id,
           EXISTS (SELECT 1 FROM timeline_event e, params
                    WHERE e.project_id = mb.project_id
                      AND e.type = 'STATUS_CHANGED' AND e.ref_type = 'TASK'
                      AND e.event_date BETWEEN params.d_start AND params.d_end
                      AND e.author IN (mb.username, mb.display_name)) AS moved,
           EXISTS (SELECT 1 FROM comment c, params
                    WHERE c.project_id = mb.project_id
                      AND c.author_user_id = mb.user_id
                      AND (c.created_at AT TIME ZONE 'Asia/Seoul')::date BETWEEN params.d_start AND params.d_end) AS commented
      FROM members mb
)
SELECT CASE WHEN GROUPING(p.project_id) = 1 THEN '' ELSE p.project_id::text END AS "사업 ID",
       CASE WHEN GROUPING(p.project_id) = 1 THEN '전체 (사업별 합)' ELSE max(p.name) END AS "사업명",
       count(*)                                         AS "대상",
       count(*) FILTER (WHERE moved)                    AS "카드 상태 변경",
       count(*) FILTER (WHERE commented)                AS "댓글",
       count(*) FILTER (WHERE moved OR commented)       AS "사용",
       round(100.0 * count(*) FILTER (WHERE moved OR commented) / nullif(count(*), 0), 1) AS "사용률 %"
  FROM usage us
  JOIN project p ON p.project_id = us.project_id
 GROUP BY ROLLUP (p.project_id)
 ORDER BY GROUPING(p.project_id), p.project_id;

\echo '== Q4-b. 아직 사용하지 않은 대상자 (독려용) =='
WITH params AS (
    SELECT :'pilot_start'::date AS d_start, :'pilot_end'::date AS d_end,
           string_to_array(:'pilot_ids', ',')::bigint[] AS ids
),
members AS (
    SELECT m.project_id, u.user_id, u.username, u.display_name, string_agg(DISTINCT m.role, ',') AS roles
      FROM params
      JOIN project_member m ON m.project_id = ANY (params.ids)
      JOIN app_user u       ON u.user_id = m.user_id
     WHERE m.role IN ('PM', 'MEMBER')
       AND u.employment_status = 'ACTIVE'
       AND m.joined_at <= params.d_end
       AND (m.left_at IS NULL OR m.left_at > params.d_start)
     GROUP BY m.project_id, u.user_id, u.username, u.display_name
)
SELECT p.name AS "사업명", mb.display_name AS "이름", mb.username AS "계정", mb.roles AS "역할"
  FROM members mb
  JOIN project p ON p.project_id = mb.project_id
  CROSS JOIN params
 WHERE NOT EXISTS (SELECT 1 FROM timeline_event e
                    WHERE e.project_id = mb.project_id
                      AND e.type = 'STATUS_CHANGED' AND e.ref_type = 'TASK'
                      AND e.event_date BETWEEN params.d_start AND params.d_end
                      AND e.author IN (mb.username, mb.display_name))
   AND NOT EXISTS (SELECT 1 FROM comment c
                    WHERE c.project_id = mb.project_id
                      AND c.author_user_id = mb.user_id
                      AND (c.created_at AT TIME ZONE 'Asia/Seoul')::date BETWEEN params.d_start AND params.d_end)
 ORDER BY p.project_id, mb.display_name;

-- -----------------------------------------------------------------------------
-- Q5. 사유 입력 품질 — PMO 표본 검토용 (3·6주 차)
--   일정 변경(SCHEDULE_CHANGED: Task·마일스톤·사업 기간) 기록. 판정은 사람이 한다.
--   5자 미만 사유는 '짧음'으로 표시만 한다. Q5-b는 실행할 때마다 다른 20건을 뽑는다
-- -----------------------------------------------------------------------------
\echo '== Q5-a. 일정 변경 사유 현황 =='
WITH params AS (
    SELECT :'pilot_start'::date AS d_start, :'pilot_end'::date AS d_end,
           string_to_array(:'pilot_ids', ',')::bigint[] AS ids
)
SELECT p.name                                                             AS "사업명",
       count(*)                                                           AS "일정 변경",
       count(*) FILTER (WHERE length(btrim(coalesce(e.reason, ''))) < 5)   AS "짧은 사유(5자 미만)"
  FROM params
  JOIN timeline_event e ON e.project_id = ANY (params.ids)
  JOIN project p        ON p.project_id = e.project_id
 WHERE e.type = 'SCHEDULE_CHANGED'
   AND e.event_date BETWEEN params.d_start AND params.d_end
 GROUP BY p.project_id, p.name
 ORDER BY p.project_id;

\echo '== Q5-b. 검토 표본 20건 =='
WITH params AS (
    SELECT :'pilot_start'::date AS d_start, :'pilot_end'::date AS d_end,
           string_to_array(:'pilot_ids', ',')::bigint[] AS ids
)
SELECT p.name       AS "사업명",
       e.event_date AS "일자",
       e.summary    AS "변경",
       e.reason     AS "사유",
       e.author     AS "작성자",
       CASE WHEN length(btrim(coalesce(e.reason, ''))) < 5 THEN '짧음' ELSE '' END AS "표시"
  FROM params
  JOIN timeline_event e ON e.project_id = ANY (params.ids)
  JOIN project p        ON p.project_id = e.project_id
 WHERE e.type = 'SCHEDULE_CHANGED'
   AND e.event_date BETWEEN params.d_start AND params.d_end
 ORDER BY random()
 LIMIT 20;

-- -----------------------------------------------------------------------------
-- Q6. 정부사업 의무 기한 누락 (매주, 목표 0건)
--   기한 초과 = 완료일 없음 + 기한 < 오늘 (앱의 OVERDUE 계산과 같다)
--   늦은 완료 = 파일럿 기간에 완료했지만 완료일 > 기한
-- -----------------------------------------------------------------------------
\echo '== Q6-a. 의무 기한 =='
WITH params AS (
    SELECT :'pilot_start'::date AS d_start, :'pilot_end'::date AS d_end,
           string_to_array(:'pilot_ids', ',')::bigint[] AS ids,
           (now() AT TIME ZONE 'Asia/Seoul')::date AS today
)
SELECT p.project_id AS "사업 ID",
       p.name       AS "사업명",
       count(o.obligation_id) FILTER (WHERE o.deadline BETWEEN params.d_start AND least(params.d_end, params.today))
                                                                         AS "기간 내 기한 도래",
       count(o.obligation_id) FILTER (WHERE o.done_date IS NULL AND o.deadline < params.today)
                                                                         AS "기한 초과(미완료)",
       count(o.obligation_id) FILTER (WHERE o.done_date > o.deadline
                                        AND o.done_date BETWEEN params.d_start AND params.d_end)
                                                                         AS "늦은 완료"
  FROM params
  JOIN project p          ON p.project_id = ANY (params.ids) AND p.type = 'GOV'
  LEFT JOIN gov_grant g   ON g.project_id = p.project_id
  LEFT JOIN obligation o  ON o.grant_id = g.grant_id
 GROUP BY p.project_id, p.name
 ORDER BY p.project_id;

\echo '== Q6-b. 기한 초과·늦은 완료 목록 =='
WITH params AS (
    SELECT :'pilot_start'::date AS d_start, :'pilot_end'::date AS d_end,
           string_to_array(:'pilot_ids', ',')::bigint[] AS ids,
           (now() AT TIME ZONE 'Asia/Seoul')::date AS today
)
SELECT p.name      AS "사업명",
       o.title     AS "의무 일정",
       o.type      AS "유형",
       o.deadline  AS "기한",
       o.done_date AS "완료일",
       CASE WHEN o.done_date IS NULL THEN '기한 초과 ' || (params.today - o.deadline) || '일'
            ELSE '늦은 완료 ' || (o.done_date - o.deadline) || '일' END AS "구분"
  FROM params
  JOIN project p    ON p.project_id = ANY (params.ids) AND p.type = 'GOV'
  JOIN gov_grant g  ON g.project_id = p.project_id
  JOIN obligation o ON o.grant_id = g.grant_id
 WHERE (o.done_date IS NULL AND o.deadline < params.today)
    OR (o.done_date > o.deadline AND o.done_date BETWEEN params.d_start AND params.d_end)
 ORDER BY o.deadline;

ROLLBACK;
