-- =============================================================================
-- V21: 이메일 = 한 사람, 소속(사번)은 여러 개 (docs/decisions/E-14-email-identity.md)
--
-- e-HR에는 본사(A 사번)와 자회사(PA 사번)를 겸직하는 사람이 같은 이메일로 2행 있다.
-- 동기화는 이메일로 사람을 묶어 app_user 1명을 만들고, 행(사번)마다 소속 1행을 남긴다.
--   app_user               : 사람. emp_no·dept_code·is_dept_head 등은 대표 소속(재직 → 본사 우선) 값
--   app_user_affiliation   : 소속. 소관 팀장 판정은 재직 중인 소속 전체로 한다
-- 소속이 없는 사용자(로컬 시드 등)는 지금처럼 app_user 값으로 판정한다.
-- =============================================================================

CREATE TABLE app_user_affiliation (
    affiliation_id    BIGSERIAL PRIMARY KEY,
    user_id           BIGINT       NOT NULL REFERENCES app_user (user_id) ON DELETE CASCADE,
    emp_no            VARCHAR(50)  NOT NULL,
    company           VARCHAR(10)  NOT NULL,
    dept_code         VARCHAR(50),
    dept_name         VARCHAR(200),
    rank_name         VARCHAR(100),
    position_code     VARCHAR(50),
    is_dept_head      BOOLEAN      NOT NULL DEFAULT FALSE,
    employment_status VARCHAR(20)  NOT NULL,
    created_by        VARCHAR(100) NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by        VARCHAR(100) NOT NULL,
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_app_user_affiliation_emp_no UNIQUE (emp_no),
    CONSTRAINT ck_app_user_affiliation_company CHECK (company IN ('HQ', 'SUB')),
    CONSTRAINT ck_app_user_affiliation_status CHECK (employment_status IN ('ACTIVE', 'LEAVE', 'RETIRED'))
);

CREATE INDEX idx_app_user_affiliation_user ON app_user_affiliation (user_id);
CREATE INDEX idx_app_user_affiliation_dept_head ON app_user_affiliation (dept_code) WHERE is_dept_head;

-- 이미 동기화된 사용자의 사번·부서를 소속 1행으로 옮긴다 (회사 구분 규칙은 ehr.mapping.subsidiary-emp-no-prefixes 기본값 PA)
INSERT INTO app_user_affiliation (user_id, emp_no, company, dept_code, dept_name, rank_name, position_code,
                                  is_dept_head, employment_status, created_by, updated_by)
SELECT user_id, emp_no,
       CASE WHEN emp_no LIKE 'PA%' THEN 'SUB' ELSE 'HQ' END,
       dept_code, dept, rank_name, position_code, is_dept_head, employment_status, 'V21', 'V21'
  FROM app_user
 WHERE emp_no IS NOT NULL;

-- 사람 = 이메일. 비어 있는 값('')은 메일이 없던 기존 계정이라 제외한다
CREATE UNIQUE INDEX uq_app_user_email_lower ON app_user (lower(email)) WHERE email <> '';
