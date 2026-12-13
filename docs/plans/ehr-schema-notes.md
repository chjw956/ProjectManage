# e-HR(hub-portal) 스키마 조사 노트

- 조사일: 2026-12-09 / 계획: [`slice-ehr-db.md`](slice-ehr-db.md) §7
- 대상: MariaDB 10.5.29, 스키마 `hub-portal`, 테이블 `sys_dept`(부서마스터), `sys_user`(사원마스터). 접속 정보는 `backend/.env`에만 둔다
- 조회한 것: `information_schema`의 구조, 건수, 코드값별 건수, 공통코드표. **개인 데이터 행은 가져오지 않았다**
- 저장소에 커밋한다 (결정 E-4, 2026-12-10). 테이블·코드 의미·집계 건수만 적고 접속 정보·개인 데이터는 적지 않는다

---

## 1. 접속 환경에서 발견한 것 (조치 필요)

| 항목 | 확인 결과 | 영향 |
| --- | --- | --- |
| 받은 계정 | `root@%`, `ALL PRIVILEGES ON *.* WITH GRANT OPTION` | 연동 계정으로 쓰면 안 된다. 우리 코드·설정이 유출되면 e-HR DB 전체를 쓰고 지울 수 있다. **조회 전용 계정 필요** (§5) |
| TLS | 서버가 TLS를 지원하지 않음 | 계정·사원 정보가 사내망에 평문으로 오간다. 정보보안 확인 필요 |
| 서버 문자셋 | `latin1` (테이블은 `utf8mb4_general_ci`) | 접속 시 `utf8mb4`를 명시해야 한글이 안 깨진다 |

## 2. `sys_user` (사원마스터, 4,869행)

| 컬럼 | 타입 | 뜻 | 사용 |
| --- | --- | --- | --- |
| `user_id` | varchar(10) | 포털 내부 시퀀스 | ✗ |
| `emp_no` | varchar(50) **PK** | 사번 | ✓ 매칭 키 |
| `user_name` | varchar(100) | 이름 | ✓ |
| `login_id` | varchar(50) | 로그인 ID | ✓ (중복 있음, §4) |
| `login_pwd` | varchar(256) | 비밀번호 단방향 해시 | **✗ 절대 가져오지 않음** |
| `dept_cd` | varchar(20) | 부서코드 | ✓ |
| `sex_cd` | varchar(10) | 성별 | ✗ |
| `mobile_no` | varchar(15) | 휴대폰 | ✗ |
| `birth_date` | varchar(10) | 생년월일 | ✗ |
| `email` | varchar(100) | 이메일 | ✓ (75%가 비어 있음) |
| `job_cd` | varchar(10) | 직책 코드 (공통코드 `JOB_CD`) | ✓ 팀장 판정·역할 규칙 |
| `spot_cd` | varchar(10) | 직위 코드 (공통코드 `SPOT_CD`) | ✓ 직급 표시 |
| `retire_flag` | char(1) | 퇴직 여부 `Y`/`N` | ✓ 재직상태 |
| `retire_date` | varchar(10) | 퇴직일 `YYYYMMDD` | 선택 (기록용) |
| `enter_date` | varchar(50) | 입사일 (형식 섞임) | ✗ |
| `change_pwd_date` | varchar(50) | 비밀번호 변경일 | ✗ |
| `reg_user_id`, `reg_dt`, `chg_user_id`, `chg_dt` | | 등록·수정 이력 | ✗ (`chg_dt`는 변경분 조회에 쓸 수 있음) |

## 3. `sys_dept` (부서마스터, 952행)

| 컬럼 | 타입 | 뜻 | 사용 |
| --- | --- | --- | --- |
| `plant_cd` | varchar(20) | 사업장(Plant) 코드 | 선택 |
| `dept_cd` | varchar(20) **PK** | 부서코드 | ✓ |
| `dept_name` | varchar(100) | 부서명 | ✓ |
| `up_dept_cd` | varchar(50) | 상위 부서코드 | ✓ 계층 (하위 부서 포함 규칙) |
| `dept_lvl` | int | 부서 레벨 0~9 | 선택 |
| `use_flag` | char(1) | 사용 여부 `Y`/`N` | ✓ `active` |
| `sort_order`, 등록·수정 이력 | | | ✗ |

공통코드: `sys_code_grp`(그룹), `sys_code_mst`(코드·코드명). 직책 `JOB_CD`, 직위 `SPOT_CD`.

## 4. 데이터에서 확인한 것

### 재직상태
- **`retire_flag`(Y/N)만 있다. 휴직 정보가 없다.** 재직 2,433명 / 퇴직 2,436명.
- 퇴직자는 2012년부터 남아 있다(삭제되지 않음) → 퇴사 회수 판정에 쓸 수 있다.
- 퇴직 처리된 사람의 퇴직일은 모두 오늘 이전이다(미래 퇴직일 0건). 퇴직 예정자를 미리 `Y`로 바꾸지 않는 것으로 보인다.

### 계정 매칭
- 사번(`emp_no`)은 PK라 유일하다 → **사번을 매칭 키로 쓴다.**
- `login_id`는 55개가 중복이다(재직자 중 8건). `login_id`만으로는 매칭할 수 없다.
- 4,869명 중 3,736명은 `login_id` = 사번이다.

### 직책 (`job_cd`, 재직자 기준 주요 값)
| 코드 | 이름 | 재직 |
| --- | --- | --- |
| 12 | 팀원 | 1,942 |
| 14 | 조장 | 172 |
| 34 | 파트장 | 89 |
| 33 | 팀장 | 81 |
| 13 | 반장 | 52 |
| 32 | 센터장 | 31 |
| 17 | 직장 | 11 |
| 31 | 부문장 | 9 |
| 그 외 | 그룹장(57), 공장장(51), 연구소장(53), 실장(52), 본부장(25) 등 | 각 1~6 |

- 공통코드에 없는 값: `16`(787명, 모두 퇴직), `01`(20명, 모두 퇴직), `35`, `JC00005`(재직 2), 빈 값(재직 2).
- 팀장 여부 플래그는 따로 없다 → **직책 코드 집합으로 판정**해야 한다(§6 E-8).

### 직위 (`spot_cd`)
- 많이 쓰는 `28`(기사), `39`(책임)는 공통코드에 있다.
- **`29`(777명) 등 상당수 코드가 공통코드에 없다** → 직급 이름을 못 붙이는 사람이 많다. 이름이 없으면 비워 둔다.

### 부서
- 사용 538 / 미사용 414. 미사용 부서는 대부분 레벨 0(상위 없음)이다.
- 정리가 필요한 데이터(소수): 재직자가 미사용 부서에 7명, 없는 부서코드에 2명. 상위 부서가 없는 부서코드를 가리키는 부서 3개, 사용 중인데 상위가 미사용인 부서 2개.

### 그 외
- 이메일이 비어 있는 사람이 3,635명이다. 지금 `app_user.email`은 NOT NULL이라 빈 문자열로 넣는다(기존 처리).

## 5. IT에 요청할 것

1. **조회 전용 계정**: `hub-portal`의 `sys_user`, `sys_dept`, `sys_code_mst`에 SELECT만. 가능하면 비밀번호 해시·휴대폰·생년월일을 뺀 **뷰**에만 권한을 주는 방식(가져오지 않는 컬럼은 볼 수도 없게).
2. 접속 허용 호스트를 우리 서버로 제한 (`'<계정>'@'<서버 IP>'`).
3. TLS 사용 가능 여부. 어렵다면 평문 전송을 정보보안에서 허용하는지.
4. `hub-portal`이 e-HR 원본에서 **언제·얼마나 자주** 갱신되는지 (우리 배치 시각을 그 뒤로 잡는다).
5. 휴직자를 구분할 방법이 있는지 (다른 테이블·원본 e-HR).
6. 공통코드에 없는 직책·직위 코드(`16`, `01`, `35`, `JC00005`, 직위 `29` 등)의 의미.

## 6. 계획에 반영할 것 (`slice-ehr-db.md`)

| ID | 내용 | 추천 |
| --- | --- | --- |
| E-8 | 팀장 판정 직책 코드 | ✅ **`33`(팀장), `38`(총괄팀장)** (2026-12-09 결정). 파트장·센터장·그룹장 등은 넣지 않는다 |
| E-9 | 휴직 | ✅ **나중에 처리** (2026-12-09 결정). 이번에는 `retire_flag`로 `ACTIVE`/`RETIRED`만 반영하고 `LEAVE`는 쓰지 않는다. 휴직자 권한 회수는 IT 회신 후 별도 작업 |
| E-10 | `app_user.username` | 지금은 `username` = 로그인 계정. `login_id` 중복 8건(재직)이 있어 유일하지 않다. **사번으로 매칭하고, 중복 `login_id`는 그 사람만 건너뛰고 미매칭 목록에 남긴다** (SSO 계정 체계가 정해지면 다시 본다). 구현(2026-12-13): 재직자끼리 겹치면 사번 매칭만, 퇴직자 행은 로그인 계정을 지운다 |
| E-11 | 코드표에 없는 직책·직위 | 직위 이름은 비우고 동기화는 계속한다. 역할 규칙·팀장 판정은 코드 값으로만 하므로 영향 없음 |
| E-12 | 정리가 필요한 부서 데이터 | 없는 부서코드를 가진 재직자 2명은 부서 없이 생성. 상위가 없는 부서는 최상위로 취급 |
| E-13 | 퇴직자 2,436명 (2012년부터 보존) | ✅ 로컬에 계정이 없는 퇴직자는 만들지 않는다 (2026-12-13 결정). 기존 계정의 퇴직은 회수로 처리 |

조회 SQL 초안 (필요한 컬럼만):

```sql
-- employee-query
SELECT u.emp_no, u.login_id, u.user_name AS name, u.email,
       u.dept_cd AS dept_code, d.dept_name,
       s.code_name AS rank_name, u.job_cd AS position_code,
       CASE WHEN u.job_cd IN ('33','38') THEN 'Y' ELSE 'N' END AS dept_head,
       u.retire_flag AS status_code
  FROM sys_user u
  LEFT JOIN sys_dept d ON d.dept_cd = u.dept_cd
  LEFT JOIN sys_code_mst s ON s.code_grp_cd = 'SPOT_CD' AND s.code = u.spot_cd;

-- dept-query
SELECT dept_cd AS dept_code, dept_name, NULLIF(up_dept_cd, '') AS parent_dept_code,
       CASE WHEN use_flag = 'Y' THEN 1 ELSE 0 END AS active
  FROM sys_dept;
```

```yaml
ehr.mapping.status:
  "N": ACTIVE     # retire_flag = N
  "Y": RETIRED    # retire_flag = Y
```
