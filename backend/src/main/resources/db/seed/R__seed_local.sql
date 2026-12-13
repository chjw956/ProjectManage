-- =============================================================
-- R: 로컬 개발용 가상 시드 데이터 (Repeatable migration)
-- 실제 사업명·금액 사용 금지. 가상 데이터만 삽입.
-- application-local.yml 의 flyway.locations에
-- classpath:db/seed 추가 시에만 실행됨.
-- =============================================================
-- R__ 은 파일 내용이 바뀔 때만 재실행된다.
-- 재실행 시에도 일관된 데이터를 보장하기 위해 먼저 모든 관련 테이블을 초기화한다.
-- RESTART IDENTITY 로 시퀀스를 1부터 재시작해 아래 INSERT의 하드코딩 FK가 항상 맞는다.
-- =============================================================

TRUNCATE TABLE
    comment_mention, comment, watcher,
    audit_log, project_access_grant,
    notification, ehr_change_log, ehr_sync_run, app_user_role, dept,
    project_folder,
    template_item_evidence, template_item, project_template,
    budget_line, obligation,
    decision, weekly_update, issue,
    payment, timeline_event,
    base_event, task, milestone,
    gov_grant, project_member,
    project, app_user
RESTART IDENTITY CASCADE;

-- -------------------------
-- app_user  (user_id: kminj=1, lseoy=2, parkth=3, choisj=4, jungha=5, hanyr=6, yoonsj=7, kangdy=8)
-- 권한 확인용 가상 사용자 (local 프로필에서 X-Dev-User 헤더로 전환):
--   kminj  PM 시점 (기본 사용자)      parkth  참여자 시점
--   choisj 팀장 시점 (디지털혁신팀)    jungha  비참여자 시점
--   hanyr  퇴사자 시점                 lseoy   AI 사업 PM 시점
--   yoonsj PMO(사업 총괄) 시점          kangdy  시스템 관리자(SYS_ADMIN) 시점
-- 사번·부서코드는 FakeEhrClient(LocalFakeEhrData)와 같게 유지한다.
-- -------------------------
INSERT INTO app_user (username, display_name, email, dept, emp_no, dept_code, rank_name, position_code,
                      is_dept_head, employment_status, created_by, updated_by)
VALUES
    ('kminj',  '김민준', 'kminj@example.internal',  '디지털혁신팀', 'E0001', 'D100', '책임', NULL,     FALSE, 'ACTIVE',  'system', 'system'),
    ('lseoy',  '이서연', 'lseoy@example.internal',  '연구지원팀',   'E0002', 'D200', '책임', NULL,     FALSE, 'ACTIVE',  'system', 'system'),
    ('parkth', '박태현', 'parkth@example.internal', '개발팀',       'E0003', 'D300', '선임', NULL,     FALSE, 'ACTIVE',  'system', 'system'),
    ('choisj', '최수진', 'choisj@example.internal', '디지털혁신팀', 'E0004', 'D100', '수석', 'TEAM_LEAD', TRUE, 'ACTIVE',  'system', 'system'),
    ('jungha', '정하늘', 'jungha@example.internal', '품질팀',       'E0005', 'D400', '선임', NULL,     FALSE, 'ACTIVE',  'system', 'system'),
    ('hanyr',  '한예린', 'hanyr@example.internal',  '개발팀',       'E0006', 'D300', '선임', NULL,     FALSE, 'RETIRED', 'system', 'system'),
    ('yoonsj', '윤서준', 'yoonsj@example.internal', '연구지원팀',   'E0007', 'D200', '책임', NULL,     FALSE, 'ACTIVE',  'system', 'system'),
    ('kangdy', '강도윤', 'kangdy@example.internal', 'IT운영팀',     'E0008', 'D900', '선임', NULL,     FALSE, 'ACTIVE',  'system', 'system');

-- -------------------------
-- dept (가상 부서)
-- -------------------------
INSERT INTO dept (dept_code, dept_name, parent_dept_code, active, created_by, updated_by)
VALUES
    ('D100', '디지털혁신팀', NULL, TRUE, 'system', 'system'),
    ('D200', '연구지원팀',   NULL, TRUE, 'system', 'system'),
    ('D300', '개발팀',       NULL, TRUE, 'system', 'system'),
    ('D400', '품질팀',       NULL, TRUE, 'system', 'system'),
    ('D900', 'IT운영팀',     NULL, TRUE, 'system', 'system');

-- -------------------------
-- app_user_role: 윤서준 = PMO(사업 총괄), 강도윤 = SYS_ADMIN(시스템 관리, 사업 내용 안 봄)
-- -------------------------
INSERT INTO app_user_role (user_id, role, created_by, updated_by)
VALUES
    (7, 'PMO',       'system', 'system'),
    (8, 'SYS_ADMIN', 'system', 'system');

-- -------------------------
-- project  (project_id: ERP=1, AI=2)
-- 상태 신호는 쿼리 시 계산됨 (status 컬럼은 무시, ProjectStatusCalculator 참조)
-- -------------------------
INSERT INTO project (name, type, phase, start_date, end_date, summary, security_level, created_by, updated_by)
VALUES
    (
        '차세대 ERP 구축 프로젝트',
        'INTERNAL',
        '개발',
        '2026-01-06',
        '2027-06-30',
        '노후 ERP를 클라우드 기반 차세대 시스템으로 전환하는 사내 IT 프로젝트',
        'NORMAL',
        'kminj',
        'kminj'
    ),
    (
        'AI 기반 공정 최적화 기술 개발',
        'GOV',
        '1차 연도',
        '2026-03-01',
        '2027-02-28',
        '정부 R&D 과제. AI 모델을 활용해 생산 공정의 품질 불량률을 20% 이상 저감',
        'NORMAL',
        'lseoy',
        'lseoy'
    );

-- -------------------------
-- project_member
-- -------------------------
INSERT INTO project_member (project_id, user_id, role, joined_at, created_by, updated_by)
VALUES
    (1, 1, 'PM',     '2026-01-06', 'system', 'system'),
    (1, 2, 'MEMBER', '2026-02-01', 'system', 'system'),
    (1, 3, 'MEMBER', '2026-04-01', 'system', 'system'),
    (2, 2, 'PM',     '2026-03-01', 'system', 'system'),
    (2, 1, 'MEMBER', '2026-03-01', 'system', 'system');

-- 퇴사자 한예린: ERP 참여 이력 (e-HR 동기화로 회수된 상태)
INSERT INTO project_member (project_id, user_id, role, joined_at, left_at, created_by, updated_by)
VALUES (1, 6, 'MEMBER', '2026-02-01', '2026-10-31', 'system', 'system');

-- 주관 부서: ERP = 디지털혁신팀, AI = 연구지원팀
UPDATE project SET owner_dept_code = 'D100' WHERE project_id = 1;
UPDATE project SET owner_dept_code = 'D200' WHERE project_id = 2;

-- -------------------------
-- milestone
-- 오늘 기준(2026-11-21):
--   ERP '1차 개발 완료' D-55 → nextMilestone
--   AI  '중간 보고'     D-99 → nextMilestone
-- -------------------------
INSERT INTO milestone (project_id, name, type, planned_date, actual_date, status, created_by, updated_by)
VALUES
    -- project 1 (ERP)
    (1, 'RFP 확정 및 업체 선정',    'DECISION', '2026-02-28', '2026-02-28', 'DONE',    'kminj', 'kminj'),
    (1, '1차 개발 완료 (UAT 진입)', 'DELIVERY', '2027-01-15', NULL,          'PENDING', 'kminj', 'kminj'),
    (1, '시스템 최종 오픈',          'DELIVERY', '2027-06-30', NULL,          'PENDING', 'kminj', 'kminj'),
    -- project 2 (AI R&D)
    (2, '착수 보고',                 'REPORT',   '2026-04-15', '2026-04-15', 'DONE',    'lseoy', 'lseoy'),
    (2, '중간 보고',                 'REPORT',   '2027-02-28', NULL,          'PENDING', 'lseoy', 'lseoy');

-- -------------------------
-- task — 공정(parent_id NULL): task_id 1~5
-- 삽입 순서가 BIGSERIAL 값 순서를 결정하므로 공정을 먼저 삽입한다.
-- -------------------------
INSERT INTO task (project_id, parent_id, name, dept, assignee,
                  planned_start, planned_end, actual_start, actual_end,
                  status, progress, sort_order, is_work, created_by, updated_by)
VALUES
    -- ERP 공정 1: task_id=1
    (1, NULL, '요구사항 분석 및 설계', '디지털혁신팀', '김민준',
     '2026-01-06', '2026-03-31', '2026-01-06', '2026-04-05',
     'DONE', 100, 1, FALSE, 'kminj', 'kminj'),

    -- ERP 공정 2: task_id=2
    (1, NULL, '개발 및 단위 테스트', '디지털혁신팀', '박태현',
     '2026-04-01', '2026-10-31', '2026-04-10', NULL,
     'IN_PROGRESS', 50, 2, FALSE, 'kminj', 'kminj'),

    -- ERP 공정 3: task_id=3
    (1, NULL, '통합 테스트 및 UAT', '디지털혁신팀', '김민준',
     '2026-11-01', '2027-01-15', '2026-11-10', NULL,
     'IN_PROGRESS', 10, 3, FALSE, 'kminj', 'kminj'),

    -- AI 공정 1: task_id=4
    (2, NULL, '1차 연도 연구 수행', '연구지원팀', '이서연',
     '2026-03-01', '2027-02-28', '2026-03-05', NULL,
     'IN_PROGRESS', 40, 1, FALSE, 'lseoy', 'lseoy'),

    -- AI 공정 2: task_id=5
    (2, NULL, '현장 적용 및 검증', '기술지원팀', '박태현',
     '2027-03-01', '2027-12-31', NULL, NULL,
     'PENDING', 0, 2, FALSE, 'lseoy', 'lseoy');

-- -------------------------
-- task — 세부 Task(parent_id NOT NULL): task_id 6~17
-- -------------------------
INSERT INTO task (project_id, parent_id, name, dept, assignee,
                  planned_start, planned_end, actual_start, actual_end,
                  status, progress, sort_order, is_work, created_by, updated_by)
VALUES
    -- ERP 공정1 (parent_id=1) 세부 ----------------
    -- task_id=6
    (1, 1, 'AS-IS 프로세스 조사', '디지털혁신팀', '김민준',
     '2026-01-06', '2026-01-31', '2026-01-06', '2026-01-28',
     'DONE', 100, 1, FALSE, 'kminj', 'kminj'),

    -- task_id=7
    (1, 1, 'TO-BE 아키텍처 설계', '디지털혁신팀', '이서연',
     '2026-02-01', '2026-03-31', '2026-02-01', '2026-04-05',
     'DONE', 100, 2, FALSE, 'kminj', 'kminj'),

    -- ERP 공정2 (parent_id=2) 세부 ----------------
    -- task_id=8
    (1, 2, '핵심 모듈 개발', '디지털혁신팀', '박태현',
     '2026-04-01', '2026-07-31', '2026-04-10', NULL,
     'IN_PROGRESS', 80, 1, FALSE, 'kminj', 'kminj'),

    -- task_id=9
    (1, 2, '보고서·출력 모듈 개발', '디지털혁신팀', '박태현',
     '2026-07-01', '2026-10-31', '2026-09-01', NULL,
     'IN_PROGRESS', 20, 2, FALSE, 'kminj', 'kminj'),

    -- task_id=10  (계획 종료일 2026-10-31이 지났고 미완료 → 화면에 "지연"으로 계산됨. 지연은 저장 상태가 아니다)
    (1, 2, '단위 테스트 수행', '디지털혁신팀', '이서연',
     '2026-10-01', '2026-10-31', '2026-10-05', NULL,
     'IN_PROGRESS', 0, 3, FALSE, 'kminj', 'kminj'),

    -- ERP 공정3 (parent_id=3) 세부 ----------------
    -- task_id=11
    (1, 3, '통합 테스트 계획 수립', '디지털혁신팀', '김민준',
     '2026-11-01', '2026-11-30', '2026-11-10', NULL,
     'IN_PROGRESS', 30, 1, FALSE, 'kminj', 'kminj'),

    -- task_id=12
    (1, 3, 'UAT 시나리오 작성', '디지털혁신팀', '이서연',
     '2026-12-01', '2026-12-31', NULL, NULL,
     'PENDING', 0, 2, FALSE, 'kminj', 'kminj'),

    -- task_id=13
    (1, 3, 'UAT 실시 및 결함 조치', '디지털혁신팀', '박태현',
     '2027-01-02', '2027-01-15', NULL, NULL,
     'PENDING', 0, 3, FALSE, 'kminj', 'kminj'),

    -- AI 공정1 (parent_id=4) 세부 -----------------
    -- task_id=14
    (2, 4, 'AI 모델 프로토타입 개발', '연구지원팀', '이서연',
     '2026-03-01', '2026-07-31', '2026-03-05', '2026-08-10',
     'DONE', 100, 1, FALSE, 'lseoy', 'lseoy'),

    -- task_id=15
    (2, 4, '중간 성과 평가 준비', '연구지원팀', '이서연',
     '2026-07-01', '2026-09-30', '2026-07-10', NULL,
     'IN_PROGRESS', 60, 2, FALSE, 'lseoy', 'lseoy'),

    -- task_id=16
    (2, 4, '연차 보고서 작성', '연구지원팀', '이서연',
     '2027-01-01', '2027-02-28', NULL, NULL,
     'PENDING', 0, 3, FALSE, 'lseoy', 'lseoy'),

    -- AI 공정2 (parent_id=5) 세부 -----------------
    -- task_id=17
    (2, 5, '파일럿 라인 선정', '기술지원팀', '박태현',
     '2027-03-01', '2027-04-30', NULL, NULL,
     'PENDING', 0, 1, FALSE, 'lseoy', 'lseoy');

-- -------------------------
-- base_event  (base_event_id=1)
-- -------------------------
INSERT INTO base_event (project_id, name, planned_date, memo, created_by, updated_by)
VALUES
    (2, 'JV 설립', '2027-01-15', '가상 법인 설립 및 초기 출자 완료 가정.', 'lseoy', 'lseoy');

-- -------------------------
-- payment (가상 항목·금액, 원 단위. slice-budget.md §H)
-- 예산 화면의 모든 상태가 보이게: 집행, 초과 집행, 지연, 예정, 설립 전·후,
-- 집행 주체 미지정, 계획금액 미정, 입력 확인 필요
-- -------------------------
INSERT INTO payment (project_id, name, pay_type, executor_type, planned_date, planned_amount,
                     actual_date, actual_amount, check_flag, approval_doc_no, created_by, updated_by)
VALUES
    (1, '가상 ERP 라이선스',      'ADVANCE', 'OWN',     '2026-02-15',  50000000, '2026-02-14', 50000000, FALSE, 'FAKE-APR-0001', 'kminj', 'kminj'),
    (2, '가상 AI 서버 도입',      'ADVANCE', 'OWN',     '2026-04-30', 100000000, '2026-04-28', 100000000, FALSE, 'FAKE-APR-0101', 'lseoy', 'lseoy'),
    (2, '가상 데이터 라벨링 용역', 'ADVANCE', 'PARTNER', '2026-06-15',  40000000, '2026-06-20', 42000000, FALSE, NULL, 'lseoy', 'lseoy'),
    (2, '가상 데이터 라벨링 용역', 'INTERIM', 'PARTNER', '2026-10-31',  60000000, NULL, NULL, FALSE, NULL, 'lseoy', 'lseoy'),
    (2, '가상 클라우드 사용료',    'OTHER',   'OWN',     '2026-11-30',  15000000, '2026-12-02', 15000000, TRUE,  NULL, 'lseoy', 'lseoy'),
    (2, '가상 파일럿 센서 설치',   'ADVANCE', 'JOINT',   '2026-12-20',  80000000, NULL, NULL, FALSE, NULL, 'lseoy', 'lseoy'),
    (2, '가상 모델 고도화 외주',   'INTERIM', NULL,      '2027-01-10',  50000000, NULL, NULL, FALSE, NULL, 'lseoy', 'lseoy'),
    (2, '가상 파일럿 센서 설치',   'FINAL',   'JOINT',   '2027-02-15', 120000000, NULL, NULL, FALSE, NULL, 'lseoy', 'lseoy'),
    (2, '가상 성능 검증 시험',     'FINAL',   'JV',      '2027-02-20', NULL,      NULL, NULL, FALSE, NULL, 'lseoy', 'lseoy'),
    (2, '가상 결과 보고서 인쇄',   'OTHER',   'OWN',     '2027-02-25',   3000000, NULL, NULL, FALSE, NULL, 'lseoy', 'lseoy');

-- -------------------------
-- timeline_event  (event_id: 1~6)
-- 마지막 이벤트가 14일 이내여야 "미갱신" CAUTION이 발생하지 않는다.
-- ERP 최종 이벤트: 2026-11-10 (11일 전)
-- AI  최종 이벤트: 2026-11-15 (6일 전)
-- -------------------------
INSERT INTO timeline_event (project_id, event_date, type, summary, author, source, importance, created_by, updated_by)
VALUES
    (1, '2026-01-06', 'START',        '차세대 ERP 구축 프로젝트 착수',                          '김민준', 'MANUAL', 2, 'kminj', 'kminj'),
    (1, '2026-02-28', 'DECISION',     'ERP 솔루션 최종 선정 — A사 제품으로 확정',               '김민준', 'MANUAL', 2, 'kminj', 'kminj'),
    (1, '2026-11-10', 'ISSUE_OPENED', 'ERP 보안 감사 요건 추가 이슈 등록',                       '김민준', 'MANUAL', 1, 'kminj', 'kminj'),
    (2, '2026-03-01', 'START',        'AI 기반 공정 최적화 기술 개발 착수',                       '이서연', 'MANUAL', 2, 'lseoy', 'lseoy'),
    (2, '2026-04-15', 'REPORT',       '전담기관 착수 보고 완료. 연구계획서 최종 승인',            '이서연', 'MANUAL', 1, 'lseoy', 'lseoy'),
    (2, '2026-11-15', 'STATUS_CHANGED','1차 연도 중간 연구 현황 점검 완료',                       '이서연', 'MANUAL', 0, 'lseoy', 'lseoy');

-- -------------------------
-- decision
-- event_id=2: ERP DECISION 이벤트 참조
-- -------------------------
INSERT INTO decision (project_id, event_id, decision_date, content, background, alternatives, reason, decider, status, created_by, updated_by)
VALUES
    (
        1, 2,
        '2026-02-28',
        'ERP 솔루션을 A사 제품으로 최종 선정',
        '총 3개 업체가 제안서를 제출했으며, 기술·가격·유지보수 항목을 종합 평가함',
        'B사: 기능 완성도 높으나 커스터마이징 비용 과다. C사: 가격 경쟁력 있으나 레퍼런스 부족',
        'A사가 기술 점수 1위이며 사내 보안 요건을 충족하는 유일한 제품',
        '김민준', 'VALID', 'kminj', 'kminj'
    ),
    (
        2, NULL,
        '2026-03-15',
        '1차 연도 AI 모델 아키텍처를 CNN 기반 이상 탐지 모델로 결정',
        '초기 데이터 분석 결과 이미지 기반 불량 패턴이 전체의 70%를 차지함',
        'RNN 기반 시계열 모델도 검토했으나 현재 데이터셋 구조에 적합하지 않음',
        '이미지 데이터 비율 고려 시 CNN이 초기 성능 목표(불량률 20% 저감) 달성에 유리',
        '이서연', 'VALID', 'lseoy', 'lseoy'
    );

-- -------------------------
-- issue
-- ERP: HIGH 이슈(OPEN, 기한 미초과) → CAUTION 신호 발생
--       MID 이슈(IN_PROGRESS)       → 신호에 영향 없음
-- AI:  이슈 없음 → NORMAL 신호 유지
-- -------------------------
INSERT INTO issue (project_id, title, grade, assignee, occurred_at, target_date, response, status, created_by, updated_by)
VALUES
    (
        1,
        'ERP 보안 감사 요건 추가 — 개인정보 처리 방침 반영 필요',
        'HIGH', '김민준', '2026-11-10', '2026-12-15',
        '법무팀 협의 진행 중. 12월 중 처리 목표.',
        'OPEN', 'kminj', 'kminj'
    ),
    (
        1,
        'ERP 연동 레거시 시스템 인터페이스 명세 미확인',
        'MID', '박태현', '2026-03-10', '2026-12-31',
        '레거시 담당 부서에 명세서 제공 요청. 연말 수령 예정.',
        'IN_PROGRESS', 'kminj', 'kminj'
    );

-- -------------------------
-- gov_grant  (grant_id=1)
-- -------------------------
INSERT INTO gov_grant (project_id, task_no, agency, agreement_start, agreement_end, gov_amount, company_amount, created_by, updated_by)
VALUES
    (2, 'FAKE-2026-R&D-00001', '가상전담기관', '2026-03-01', '2027-02-28', 300000000, 100000000, 'lseoy', 'lseoy');

-- -------------------------
-- obligation
-- -------------------------
-- 상태는 계산 (완료일 있음 → 완료, 없고 기한 경과 → 초과). 화면의 모든 상태가 보이게:
-- 완료 1, 기한 초과 1(상태 신호 위험), 임박 1(대시보드 D-n·마감 알림), 이후 2
INSERT INTO obligation (grant_id, type, title, deadline, done_date, submission_url, memo, created_by, updated_by)
VALUES
    (1, 'REPORT',     '착수 보고서 제출',          '2026-04-15', '2026-04-14', 'https://gw.example.internal/fake/report-0', NULL, 'lseoy', 'lseoy'),
    (1, 'SETTLEMENT', '상반기 사업비 중간 정산',    '2026-12-05', NULL, NULL, '가상 전담기관 정산 시스템 제출', 'lseoy', 'lseoy'),
    (1, 'REPORT',     '1차년도 중간보고',          '2026-12-23', NULL, NULL, NULL, 'lseoy', 'lseoy'),
    (1, 'REPORT',     '1차년도 연차보고',          '2027-02-28', NULL, NULL, NULL, 'lseoy', 'lseoy'),
    (1, 'OUTCOME',    '성과 활용 보고 (종료 후 1년)', '2028-02-28', NULL, NULL, '사업 종료 후 추적 기간', 'lseoy', 'lseoy');

-- -------------------------
-- budget_line
-- -------------------------
-- 비목 예산 합계 400백만원 = 정부출연금 300 + 기업부담금 100 (불일치 경고 없음). 집행액은 연결된 집행 항목에서 계산
INSERT INTO budget_line (grant_id, item_name, budget, created_by, updated_by)
VALUES
    (1, '인건비',      150000000, 'lseoy', 'lseoy'),
    (1, '연구재료비',     80000000, 'lseoy', 'lseoy'),
    (1, '외주용역비',    120000000, 'lseoy', 'lseoy'),
    (1, '연구장비비',     50000000, 'lseoy', 'lseoy');

-- 집행 항목 ↔ 비목 연결 (payment_id는 위 INSERT 순서). 비목이 없는 집행은 "미연결"로 보인다
UPDATE payment SET budget_line_id = 4 WHERE payment_id = 2;        -- 가상 AI 서버 도입 → 연구장비비 (초과 집행)
UPDATE payment SET budget_line_id = 3 WHERE payment_id IN (3, 4);  -- 가상 데이터 라벨링 용역 → 외주용역비
UPDATE payment SET budget_line_id = 2 WHERE payment_id = 5;        -- 가상 클라우드 사용료 → 연구재료비 (입력 확인 필요라 집행액에서 빠짐)

-- -------------------------
-- evidence_item (증빙 체크리스트, slice-evidence.md §D). 유형 코드표(evidence_type)는 V13이 넣는다
-- 화면의 모든 상태가 보이게: 확인완료·제출·해당없음·누락(집행됨 / 기한 지난 의무 일정)·누락 아님(계획만, 기한 전)
-- payment_id·obligation_id는 위 INSERT 순서
-- -------------------------
INSERT INTO evidence_item (project_id, target_type, target_id, evidence_type_id, status, na_reason,
                           confirmed_by, confirmed_at, created_by, updated_by)
SELECT 2, v.target_type, v.target_id, t.evidence_type_id, v.status, v.na_reason,
       CASE WHEN v.status = 'CONFIRMED' THEN (SELECT user_id FROM app_user WHERE username = 'lseoy') END,
       CASE WHEN v.status = 'CONFIRMED' THEN TIMESTAMPTZ '2026-05-02 10:00:00+09' END,
       'lseoy', 'lseoy'
  FROM (VALUES
        ('PAYMENT',    2, 'TAX_INVOICE',   'CONFIRMED',      NULL),
        ('PAYMENT',    2, 'STATEMENT',     'SUBMITTED',      NULL),
        ('PAYMENT',    2, 'INSPECTION',    'MISSING',        NULL),   -- 누락 (집행됨)
        ('PAYMENT',    3, 'TAX_INVOICE',   'MISSING',        NULL),   -- 누락
        ('PAYMENT',    3, 'STATEMENT',     'NOT_APPLICABLE', '가상 용역 계약상 거래명세서 미발행'),
        ('PAYMENT',    4, 'TAX_INVOICE',   'MISSING',        NULL),   -- 계획만(지연) → 누락 아님
        ('PAYMENT',    5, 'TAX_INVOICE',   'SUBMITTED',      NULL),
        ('OBLIGATION', 1, 'RESULT_REPORT', 'CONFIRMED',      NULL),
        ('OBLIGATION', 2, 'RESULT_REPORT', 'MISSING',        NULL),   -- 누락 (기한 초과)
        ('OBLIGATION', 3, 'RESULT_REPORT', 'MISSING',        NULL)    -- 기한 전 → 누락 아님
       ) AS v(target_type, target_id, code, status, na_reason)
  JOIN evidence_type t ON t.code = v.code;

-- 제출·확인완료 증빙의 파일 링크 (가상 URL)
INSERT INTO document_link (project_id, title, doc_type, source, original_url, created_by, updated_by)
SELECT 2, '가상 증빙 ' || e.evidence_item_id, 'pdf', 'URL',
       'https://gw.example.internal/fake/evidence-' || e.evidence_item_id || '.pdf', 'lseoy', 'lseoy'
  FROM evidence_item e WHERE e.status IN ('SUBMITTED', 'CONFIRMED') ORDER BY e.evidence_item_id;
INSERT INTO document_ref (document_id, ref_type, ref_entity_id, created_by, updated_by)
SELECT d.document_id, 'EVIDENCE', e.evidence_item_id, 'lseoy', 'lseoy'
  FROM evidence_item e
  JOIN document_link d ON d.original_url = 'https://gw.example.internal/fake/evidence-' || e.evidence_item_id || '.pdf';

-- -------------------------
-- project_folder (가상 경로 — 로컬 개발용)
-- /tmp/nas-mock/ 하위 경로를 사용한다.
-- 실제 NAS 마운트 경로는 application-local.yml의 nas.allowed-roots에 등록한다.
-- -------------------------
INSERT INTO project_folder (project_id, label, nas_path, description, sort_order, created_by, updated_by)
VALUES
    (1, '계약 증적', '/tmp/nas-mock/erp/contract', 'ERP 구축 계약 관련 증빙 자료', 1, 'kminj', 'kminj'),
    (1, '중간보고 자료', '/tmp/nas-mock/erp/report', 'ERP 중간 보고 발표 자료 및 회의록', 2, 'kminj', 'kminj'),
    (2, '착수보고 자료', '/tmp/nas-mock/ai-rnd/kickoff', 'AI R&D 착수보고 발표 자료', 1, 'lseoy', 'lseoy');

-- -------------------------
-- 가상 기밀 사업 (project_id=3)
-- 참여자: 김민준(PM)만. 디지털혁신팀 팀장(최수진)에게는 목록에 이름·상태만 보이고,
-- 그 외 사용자에게는 목록에도 나오지 않는다.
-- -------------------------
INSERT INTO project (name, type, phase, start_date, end_date, summary, security_level,
                     owner_dept_code, created_by, updated_by)
VALUES ('가상 소재 공정 고도화 과제', 'INTERNAL', '실행', '2026-05-01', '2027-04-30',
        '가상 기밀 사업 (권한 확인용)', 'SECRET', 'D100', 'kminj', 'kminj');

INSERT INTO project_member (project_id, user_id, role, joined_at, created_by, updated_by)
VALUES (3, 1, 'PM', '2026-05-01', 'system', 'system');

-- -------------------------
-- 세부 Task 담당자 사용자 지정 (내 업무 확인용): 표시 이름이 같은 참여자로 연결
-- -------------------------
UPDATE task t
   SET assignee_user_id = u.user_id
  FROM app_user u
 WHERE t.parent_id IS NOT NULL
   AND t.assignee = u.display_name;

-- -------------------------
-- 기밀 사업 열람 권한 이력 (만료된 것): 윤서준(PMO) → 가상 기밀 사업, 김민준(PM) 승인
-- -------------------------
INSERT INTO project_access_grant (project_id, grantee_user_id, requested_reason, requested_days, status,
                                  decided_by, decided_at, decision_comment, expires_at, created_by, updated_by)
VALUES (3, 7, '분기 포트폴리오 점검 (가상)', 7, 'APPROVED',
        1, '2026-10-01 10:00:00+09', '점검 기간만 승인', '2026-10-08 10:00:00+09', 'yoonsj', 'kminj');

-- -------------------------
-- 업무 카드(칸반) 확인용: 검토 상태, 우선순위, 담당자 관찰, 멘션 댓글 (가상)
-- -------------------------
UPDATE task SET status = 'REVIEW', progress = 90 WHERE task_id = 8;     -- 핵심 모듈 개발 → 검토
UPDATE task SET priority = 'HIGH' WHERE task_id IN (8, 10);
UPDATE task SET priority = 'MID'  WHERE task_id = 9;

INSERT INTO watcher (project_id, target_type, target_id, user_id, created_by, updated_by)
SELECT t.project_id, 'TASK', t.task_id, t.assignee_user_id, 'system', 'system'
  FROM task t WHERE t.assignee_user_id IS NOT NULL;

INSERT INTO comment (project_id, target_type, target_id, author_user_id, body, created_by, updated_by)
VALUES
    (1, 'TASK', 8, 1, '@parkth 검토 의견 반영 부탁드려요. 출력 모듈과 인터페이스 맞춰야 합니다.', 'kminj', 'kminj'),
    (1, 'TASK', 8, 3, '반영 중입니다. 이번 주 안에 다시 올리겠습니다.', 'parkth', 'parkth');

INSERT INTO comment_mention (comment_id, user_id, created_by, updated_by)
SELECT c.comment_id, 3, 'system', 'system' FROM comment c WHERE c.body LIKE '@parkth%';

-- -------------------------
-- 2b 기록 화면 확인용 (가상): 결정자·이슈 담당자 사용자 연결, 해결된 이슈, 지난주 주간 업데이트
-- -------------------------
UPDATE decision SET decider_user_id = u.user_id, impact = CASE decision.project_id WHEN 1 THEN 'ERP 전 모듈, 유지보수 계약' END
  FROM app_user u WHERE decision.decider = u.display_name;
UPDATE issue SET assignee_user_id = u.user_id FROM app_user u WHERE issue.assignee = u.display_name;

INSERT INTO issue (project_id, title, grade, assignee, assignee_user_id, occurred_at, target_date, response,
                   status, resolution, resolved_at, created_by, updated_by)
VALUES (1, 'ERP 테스트 서버 사양 부족 (가상)', 'MID', '박태현', 3, '2026-10-20', '2026-11-10',
        '인프라팀에 증설 요청', 'CLOSED', '가상 서버 메모리 증설 완료, 성능 테스트 통과', '2026-11-06', 'kminj', 'parkth');

INSERT INTO timeline_event (project_id, event_date, type, summary, author, source, importance, reason, ref_type, ref_entity_id, created_by, updated_by)
SELECT 1, '2026-11-06', 'ISSUE_RESOLVED', '이슈 해결: ' || i.title, '박태현', 'MANUAL', 1, i.resolution, 'ISSUE', i.issue_id, 'parkth', 'parkth'
  FROM issue i WHERE i.status = 'CLOSED' AND i.project_id = 1;

INSERT INTO weekly_update (project_id, week_no, done_text, todo_text, issues_text, status_change, author_user_id, created_by, updated_by)
VALUES (1, '2026-W48',
        E'- 핵심 모듈 개발 검토 요청\n- 인터페이스 명세 1차 수령',
        E'- 검토 의견 반영\n- 통합 테스트 계획 수립',
        '레거시 명세 일부 누락 — 담당 부서 재요청', NULL, 1, 'kminj', 'kminj');

INSERT INTO timeline_event (project_id, event_date, type, summary, author, source, importance, ref_type, ref_entity_id, created_by, updated_by)
SELECT 1, '2026-11-27', 'WEEKLY', '주간 업데이트(2026-W48): 핵심 모듈 개발 검토 요청', '김민준', 'MANUAL', 2, 'WEEKLY', w.update_id, 'kminj', 'kminj'
  FROM weekly_update w WHERE w.project_id = 1 AND w.week_no = '2026-W48';
UPDATE weekly_update w SET event_id = e.event_id
  FROM timeline_event e WHERE e.type = 'WEEKLY' AND e.ref_entity_id = w.update_id AND w.week_no = '2026-W48';

-- -------------------------
-- 사업 템플릿 (5b, 가상 표준 — 실제 기관 양식이 아님)
-- 가상 R&D 과제(1년): 공정 4 · Task 8 · 마일스톤 3 · 의무 일정 5 · 비목 4
-- 오프셋은 협약 시작일(START) 또는 종료일(END) 기준 일수
-- -------------------------
INSERT INTO project_template (name, project_type, description, default_months, created_by, updated_by)
VALUES ('가상 R&D 과제 (1년, 가상 표준)', 'GOV', '로컬 확인용 가상 정부과제 표준 구성', 12, 'system', 'system');

INSERT INTO template_item (template_id, kind, name, dept, anchor, start_offset, end_offset, milestone_type, obligation_type, sort_order, created_by, updated_by)
SELECT t.template_id, v.kind, v.name, v.dept, v.anchor, v.so, v.eo, v.mt, v.ot, v.ord, 'system', 'system'
  FROM project_template t,
       (VALUES ('PROCESS',     '가상 착수·설계',     '연구팀', 'START',   0,   59, NULL,       NULL,         1),
               ('PROCESS',     '가상 핵심 개발',     '연구팀', 'START',  60,  239, NULL,       NULL,         4),
               ('PROCESS',     '가상 실증·평가',     '연구팀', 'START', 240,  319, NULL,       NULL,         7),
               ('PROCESS',     '가상 결과 정리',     '연구팀', 'END',   -44,    0, NULL,       NULL,        10),
               ('MILESTONE',   '가상 착수 보고',     NULL,     'START',  30, NULL, 'REPORT',   NULL,        20),
               ('MILESTONE',   '가상 시제품 완성',   NULL,     'START', 239, NULL, 'DELIVERY', NULL,        21),
               ('MILESTONE',   '가상 최종 평가',     NULL,     'END',   -14, NULL, 'REVIEW',   NULL,        22),
               ('OBLIGATION',  '가상 협약 체결 보고', NULL,    'START',  14, NULL, NULL,       'REPORT',     30),
               ('OBLIGATION',  '가상 중간보고',      NULL,     'START', 180, NULL, NULL,       'REPORT',     31),
               ('OBLIGATION',  '가상 최종보고',      NULL,     'END',    30, NULL, NULL,       'REPORT',     32),
               ('OBLIGATION',  '가상 사업비 정산',   NULL,     'END',    60, NULL, NULL,       'SETTLEMENT', 33),
               ('OBLIGATION',  '가상 성과 보고(1년 후)', NULL, 'END',   365, NULL, NULL,       'OUTCOME',    34),
               ('BUDGET_LINE', '가상 인건비',        NULL,     'START', NULL, NULL, NULL,      NULL,        40),
               ('BUDGET_LINE', '가상 연구장비비',    NULL,     'START', NULL, NULL, NULL,      NULL,        41),
               ('BUDGET_LINE', '가상 재료비',        NULL,     'START', NULL, NULL, NULL,      NULL,        42),
               ('BUDGET_LINE', '가상 위탁연구비',    NULL,     'START', NULL, NULL, NULL,      NULL,        43))
         AS v(kind, name, dept, anchor, so, eo, mt, ot, ord)
 WHERE t.name = '가상 R&D 과제 (1년, 가상 표준)';

INSERT INTO template_item (template_id, kind, parent_item_id, name, dept, anchor, start_offset, end_offset, sort_order, created_by, updated_by)
SELECT p.template_id, 'TASK', p.item_id, v.name, '연구팀', p.anchor, v.so, v.eo, v.ord, 'system', 'system'
  FROM template_item p
  JOIN (VALUES ('가상 착수·설계', '가상 요구사항 정의',   0,  29, 2),
               ('가상 착수·설계', '가상 상세 설계',      30,  59, 3),
               ('가상 핵심 개발', '가상 모델 개발',      60, 179, 5),
               ('가상 핵심 개발', '가상 시제품 제작',   150, 239, 6),
               ('가상 실증·평가', '가상 현장 실증',     240, 299, 8),
               ('가상 실증·평가', '가상 성능 평가',     280, 319, 9),
               ('가상 결과 정리', '가상 최종보고서 작성', -44, -7, 11),
               ('가상 결과 정리', '가상 성과 정리',      -14,  0, 12))
         AS v(parent, name, so, eo, ord) ON v.parent = p.name
 WHERE p.kind = 'PROCESS';

-- 중간보고에는 회의록 외에 계약서(수동 유형)도 추가 증빙으로
INSERT INTO template_item_evidence (item_id, evidence_type_id)
SELECT i.item_id, e.evidence_type_id
  FROM template_item i, evidence_type e
 WHERE i.name = '가상 중간보고' AND e.code = 'CONTRACT';
