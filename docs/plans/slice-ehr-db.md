# 슬라이스: e-HR DB 연동 (MariaDB → 본 시스템 이관)

- 참고: `docs/plans/slice-auth-ehr.md`(동기화 뼈대·안전장치·IT 질문 §9) / `docs/design.md` 8장 / `CLAUDE.md` 보안 제약
- 적용 스킬: `db-migration`, `history-logging`
- 상태: **1~3단계 완료 (2026-12-10 ~ 12-13)** — 다음은 IT 회신(조회 전용 계정) 뒤 운영 전환 (§6, §10의 4단계). 브랜치 `feat/ehr-db`
- 대상: `hub-portal` 스키마의 `sys_user`(사원), `sys_dept`(부서), 공통코드 `sys_code_mst`. **스키마 조사 결과: [`ehr-schema-notes.md`](ehr-schema-notes.md)** (결정 E-8~E-12, 조회 SQL 초안)
- 로드맵 위치: 6단계 "사내 연동"의 실제 e-HR. 설계서 9장대로 앞 단계와 병행한다

---

## 0. 요약

| 항목 | 결정(안) |
| --- | --- |
| 연동 방식 | **(나) 우리가 e-HR MariaDB에 읽기 전용 계정으로 접속해 가져온다** (사용자 결정 2026-12-09) |
| 이관 구조 | e-HR DB → **스테이징 테이블(원본 그대로)** → 검증 → 기존 `EhrSyncService`가 `app_user`·`dept`에 반영. "이관 후 진행"을 스테이징으로 구현한다 |
| 바뀌지 않는 것 | 권한의 기준은 `project_member`. **요청 처리 중 e-HR DB를 호출하지 않는다.** 판정(`AccessPolicy`)은 로컬 테이블만 읽는다 |
| 스키마 차이 흡수 | 테이블·컬럼명을 코드에 박지 않는다. **조회 SQL과 코드값 매핑을 설정**으로 둔다 (스키마 조사 결과가 나오기 전에도 개발 가능) |
| 조사에서 바뀐 점 | 재직상태는 `retire_flag`(Y/N)뿐이라 **휴직(LEAVE) 판정 불가 → 휴직은 나중에 처리(E-9)**, 팀장은 직책 코드 `33`·`38`로 판정(E-8), 매칭 키는 사번(`login_id` 중복 있음). 받은 계정이 `root`라 **조회 전용 계정을 따로 받는다** |
| 첫 이관 | **dry-run**(바꾸지 않고 결과만 계산) → 관리자가 건수 확인 → 실제 반영 |
| 전역 역할 | **자동 부여하지 않는다** (2026-12-10 결정). PMO·FINANCE는 지금처럼 **SYS_ADMIN이 확인하고 직접 지정**한다(`PUT /admin/users/{id}/roles`, 사유 필수·감사 로그). 사업별 담당·역할(PM·참여 등)은 원래대로 `project_member`에서 PM·PMO가 사업마다 정한다 |
| 새 의존성 | `org.mariadb.jdbc:mariadb-java-client`(런타임, Boot BOM 관리), `testcontainers-mariadb`(테스트, 2.x). **추가 (E-1 결정)** |

---

## 1. 지금 있는 것 (코드 확인)

| 위치 | 내용 | 이번에 |
| --- | --- | --- |
| `auth/ehr/EhrClient` | `fetchAllEmployees()`, `fetchAllDepts()` | 그대로. **`JdbcEhrClient`를 추가** |
| `FakeEhrClient` | `ehr.client=fake` | 그대로 (local·테스트) |
| `EhrSyncService.sync()` | RUNNING 검사 → 조회 → 안전장치 → 부서 upsert → 사원별 반영(회수·부서 이동 알림) → 결과 | **조회 뒤에 스테이징 저장, 코드 검증, dry-run 단계를 끼운다** |
| `EhrProperties` | `client`, `sync.*` | `db.*`, `mapping.*` 추가 |
| `app_user_role` | `(user_id, role)` UNIQUE, 역할 `SYS_ADMIN·PMO·FINANCE` | 그대로 (동기화가 바꾸지 않는다) |
| `AdminUserService` | 역할 변경 + 감사 로그 `ROLE_CHANGED` | 그대로 (역할 지정의 유일한 경로) |
| `dept` | `dept_code, dept_name, parent_dept_code, active` | 그대로 |

---

## 2. 전체 흐름

```
매일 02:00 (또는 관리자 수동 실행, dryRun 선택)
 1. RUNNING 검사 → ehr_sync_run(RUNNING, dry_run)
 2. JdbcEhrClient: e-HR MariaDB 조회 (읽기 전용 계정, 조회 SQL은 설정값)
 3. 스테이징 저장: ehr_stg_dept, ehr_stg_employee (run_id별 원본 값 그대로)
 4. 검증 → 걸리면 ABORTED, 반영 없음
    - 기존 안전장치 (빈 목록·급감·대량 회수)
    - 매핑에 없는 재직상태 코드 → 코드 목록을 메시지에 남기고 중단
    - 사번 중복, 필수값(사번·이름·부서코드) 누락 비율
 5. dry-run이면: 변경 예정 건수(생성·갱신·회수·부서 이동)만 기록하고 종료
 6. 반영: 부서 upsert → 사원별 반영(기존 규칙)
 7. SUCCESS + 스테이징 보관 기간 지난 회차 삭제
```

- 스테이징은 `FakeEhrClient`에서도 똑같이 쌓는다. 클라이언트 종류와 상관없이 같은 절차를 탄다.
- e-HR DB 장애(접속·조회 실패)는 지금처럼 `FAILED`, DB 변경 없음. 플랫폼은 마지막 동기화 값으로 동작한다.

---

## 3. e-HR DB 접속 (`JdbcEhrClient`)

### 3.1 설정

```yaml
ehr:
  client: db                    # none | fake | db
  db:
    url: ${EHR_DB_URL:}         # jdbc:mariadb://<사내 호스트>:3306/<스키마>
    username: ${EHR_DB_USER:}
    password: ${EHR_DB_PASSWORD:}
    connect-timeout-ms: 5000
    query-timeout-sec: 60
    employee-query: |           # 별칭이 계약이다 (§3.2). 실제 SQL은 스키마 조사 후 채운다
      SELECT ... AS emp_no, ... AS login_id, ...
    dept-query: |
      SELECT ... AS dept_code, ... AS dept_name, ... AS parent_dept_code, ... AS active
  mapping:
    status:                     # e-HR 재직상태 코드 → ACTIVE | LEAVE | RETIRED
      "<재직 코드>": ACTIVE
      "<휴직 코드>": LEAVE
      "<퇴직 코드>": RETIRED
```

- 접속 정보는 `.env` / `application-local.yml`·운영 환경변수에만 둔다. **커밋하지 않는다.**
- `url`이 비어 있으면 `client=db`라도 실행하지 않고 `FAILED("e-HR DB 설정 없음")`.
- 접속 URL에 `characterEncoding=utf8mb4`를 넣는다(서버 기본 문자셋이 `latin1`). 서버가 TLS를 지원하지 않는다(조사 노트 §1).
- 사내망 MariaDB만 대상이다(외부 API·외부 클라우드 호출 아님). 계정은 **조회 전용**, 필요한 뷰·테이블에만 SELECT 권한을 받는다.

### 3.2 조회 결과 계약 (컬럼 별칭)

| 별칭 | 필수 | `EhrEmployee` 필드 |
| --- | --- | --- |
| `emp_no` | ✓ | 사번 |
| `login_id` | | AD 계정 (없으면 사번으로만 매칭) |
| `name` | ✓ | 이름 |
| `email` | | 메일 |
| `dept_code` | ✓ | 부서코드 |
| `dept_name` | | 부서명 |
| `rank_name` | | 직급 |
| `position_code` | | 직책 코드 (팀장 판정 `33`·`38`, E-8) |
| `dept_head` | | 팀장 여부 (`Y`/`1`/`true`). 판정 방식이 정해지면 SQL 식으로 계산한다 |
| `status_code` | ✓ | 재직상태 **원본 코드** → `mapping.status`로 변환 |

- 테이블 구조가 달라도 SQL만 바꾸면 된다. 팀장 판정(직책코드 / 플래그 / 부서장 사번)도 SQL 식으로 흡수한다.
- MariaDB 주의: 문자셋 `utf8mb4`, `0000-00-00` 날짜는 `null`로(`zeroDateTimeBehavior`), 한 번에 전체 조회(fetch size 지정).

### 3.3 DataSource 구성

- e-HR DataSource는 **스프링 `DataSource` 빈으로 등록하지 않는다.** 등록하면 기본(PostgreSQL) DataSource 자동 설정이 꺼진다. `JdbcEhrClient` 안에서 Hikari 풀(최대 2개, 읽기 전용)을 만들고 종료 시 닫는다.
- `client=db`일 때만 만든다(`@ConditionalOnProperty`).

---

## 4. 스테이징 (V9)

```sql
ehr_stg_dept     (run_id FK, dept_code, dept_name, parent_dept_code, active)
ehr_stg_employee (run_id FK, emp_no, login_id, name, email, dept_code, dept_name,
                  rank_name, position_code, dept_head, status_code, mapped_status)
ehr_sync_run + dry_run BOOLEAN   -- dry-run이면 기존 건수 칸(created·updated·revoked·dept_changed)이 예정 건수
```

- 원본 코드(`status_code`)와 변환 값(`mapped_status`)을 함께 남겨 매핑 오류를 추적한다.
- **보관**: 최근 N회차(`ehr.staging.keep-runs`, 기본 7)만 두고 삭제한다. 개인정보 보관 기준(§9 D-19)이 정해지면 맞춘다.
- 조회 SQL이 고른 **최소 항목만** 가져온다. 주민번호·연락처·주소 등은 SELECT하지 않는다.

---

## 5. 전역 역할(PMO·FINANCE) 지정

**자동 부여하지 않는다** (2026-12-10 결정). 처음 계획한 부서·직책 규칙 자동 부여(`role_auto_rule`, `app_user_role.source`, `RoleRuleCalculator`)는 범위에서 뺀다.

| 원칙 | 내용 |
| --- | --- |
| 지정 | SYS_ADMIN이 사람을 확인하고 지정·해제한다. 기존 `PUT /api/v1/admin/users/{userId}/roles` (사유 필수, 감사 로그 `ROLE_CHANGED`) |
| 동기화 | e-HR 동기화는 `app_user_role`을 **바꾸지 않는다**. 퇴사자의 역할은 남아 있어도 `AccessPolicy`가 재직자만 통과시키므로 권한이 없다 |
| 사업별 역할 | PM·참여·승인·외부는 `project_member`에서 사업마다 PM·PMO가 정한다 (변경 없음) |
| 이유 | 사업마다 담당자와 역할이 달라 부서·직책만으로 정하기 어렵다. 전역 역할은 사람 수가 적어 관리자가 직접 지정해도 부담이 작다 |

- 퇴사자에게 남은 역할 정리(목록 표시·일괄 해제)는 5단계 관리자 콘솔에서 다룬다.

---

## 6. 첫 이관 절차 (운영 전환)

| 순서 | 작업 | 담당 |
| --- | --- | --- |
| 1 | 읽기 전용 계정·방화벽(사내망) 신청 | IT |
| 2 | 스키마 조사 (§7): 테이블·컬럼·코드값 분포 확인 → 조회 SQL·매핑 작성 | 우리 + IT |
| 3 | 개발 DB에 `client=db`로 **dry-run** → 생성·갱신·회수·부서 이동 건수 확인 | 우리 |
| 4 | 기존 사용자 매칭 점검: 사번 없는 기존 `app_user`(시드·수동 등록)가 `login_id`로 맞는지, 미매칭 목록 | 우리 |
| 5 | 운영 반영 (수동 실행) → 이후 매일 02:00 배치 | SYS_ADMIN |
| 6 | PMO·FINANCE 대상자를 연구지원·재무와 확인하고 SYS_ADMIN이 지정 (§5) | SYS_ADMIN + 연구지원·재무 |

- 첫 반영은 신규 사용자 생성이 대부분이다(참여 권한 없음 → 접근 범위는 늘지 않음). 회수 건수가 예상과 다르면 반영하지 않는다.

---

## 7. 스키마 조사 방법 (Phase 0)

실제 데이터를 저장소에 남기지 않고 **구조와 코드값 분포만** 확인한다.

```sql
-- 테이블·뷰 목록
SELECT table_name, table_type, table_rows FROM information_schema.tables WHERE table_schema = '<스키마>';
-- 컬럼
SELECT table_name, column_name, data_type, is_nullable, column_comment
  FROM information_schema.columns WHERE table_schema = '<스키마>' ORDER BY table_name, ordinal_position;
-- 코드값 분포 (개인 식별 정보 없이 건수만)
SELECT <재직상태 컬럼>, COUNT(*) FROM <사원 테이블> GROUP BY 1;
SELECT <직책 컬럼>, COUNT(*) FROM <사원 테이블> GROUP BY 1;
```

- 결과는 `docs/plans/ehr-schema-notes.md`에 **테이블·컬럼명과 코드 의미만** 정리한다(이름·사번 등 개인 데이터는 적지 않는다). 사내 시스템 구조라 커밋 여부는 §9 E-4에서 정한다.
- 확인할 것: 사원·부서 테이블(또는 뷰), 재직상태 코드 전체, 팀장 판정 필드, 부서 계층, 사번↔AD 계정, 겸직·외주 인력 표시, 퇴사자 보존 여부 (`slice-auth-ehr.md` §9 질문 중 DB에서 직접 확인 가능한 것).

---

## 8. 테스트 계획

| 구분 | 케이스 |
| --- | --- |
| `StatusCodeMapperTest` (순수) | 매핑된 코드 변환 / 매핑에 없는 코드 수집 / 공백·대소문자 정리 |
| `JdbcEhrClientTest` (Testcontainers MariaDB) | 설정 SQL·별칭으로 조회 / 필수 별칭 누락 시 명확한 오류 / 한글(utf8mb4) / `0000-00-00` / 접속 실패 → 예외 |
| `EhrSyncServiceTest` (확장) | 스테이징 저장(Fake 포함) / 모르는 재직 코드 → ABORTED·반영 없음 / dry-run은 예정 건수만, DB 변경 없음 / **동기화가 `app_user_role`을 바꾸지 않음** / 보관 회차 정리 / e-HR 장애 → FAILED, 권한 검사 계속 동작 |

---

## 9. 결정·확인 필요

| ID | 질문 | 추천 |
| --- | --- | --- |
| E-1 | 새 의존성 `mariadb-java-client`(런타임), `testcontainers-mariadb`(테스트) 추가 | ✅ **추가** (2026-12-10 결정). 드라이버 버전은 Boot BOM 관리 |
| E-2 | 역할 자동 부여를 바로 반영할지, SYS_ADMIN이 확인 후 적용할지 | ✅ **SYS_ADMIN이 확인하고 지정** (2026-12-10 결정). 부서·직책 기준도 두지 않고 관리자가 사람별로 지정한다 → 자동 부여 기능 없음 (§5) |
| E-3 | 규칙 저장 위치 | 해당 없음 (E-2로 자동 부여 규칙을 두지 않음) |
| E-4 | 스키마 조사 결과 문서를 커밋할지 | ✅ **커밋** (2026-12-10 결정). 테이블·코드 의미·집계 건수만, 접속 정보·개인 데이터 없음 |
| E-5 | 스테이징 보관 회차 | 7회차. 개인정보 보관 기준 확정 시 조정 |
| E-6 | 매핑에 없는 재직 코드 처리 | 회차 전체 중단 (잘못 회수하는 것보다 하루 늦는 것이 안전) |
| E-7 | 기존 수동 PMO·FINANCE 지정자 | 그대로 유지 (자동 부여가 없으므로 충돌 없음) |
| E-14 | 같은 이메일로 2행(본사 A·자회사 PA 사번 겸직)인 사람을 어떻게 볼지 | ✅ **이메일 = 한 사람, 사번마다 소속** (2026-12-14 결정). 이메일 없는 사람·시스템 계정은 가져오지 않는다. 상세 [`../decisions/E-14-email-identity.md`](../decisions/E-14-email-identity.md), 구현은 §10 2-2 |
| E-13 | 로컬에 계정이 없는 퇴직자(`retire_flag=Y`, 2012년부터 2,436명)를 만들지 | ✅ **만들지 않는다** (2026-12-13 결정). 로그인·권한에 쓰이지 않는 개인정보만 늘어난다. 이미 있는 계정이 퇴직으로 바뀌면 지금처럼 회수한다. 건너뛴 퇴직자는 생성 건수·미매칭에 넣지 않는다. 구현은 §10 2-1 |

조사 결과로 추가된 결정 E-8~E-12(팀장 직책 코드, 휴직, username 중복, 코드표 누락, 부서 데이터 정리)는 [`ehr-schema-notes.md`](ehr-schema-notes.md) §6.

IT에 추가로 받을 것 (조사 노트 §5): 읽기 전용 계정, 접속 호스트·포트·스키마, 방화벽 신청, 조회 대상 테이블·뷰 SELECT 권한, 개발용 접속 가능 여부(운영 데이터만 있다면 개발 중 dry-run만 허용 등).

---

## 10. 단계별 작업

| 단계 | 내용 | 완료 기준 |
| --- | --- | --- |
| 0 | 접속 준비·스키마 조사(§7), 조회 SQL·매핑 초안 | 조사 노트, dry-run 가능한 설정 |
| 1 ✅ | 의존성(E-1), `EhrProperties.db/mapping`, `StatusCodeMapper`, `JdbcEhrClient` + 테스트 | `JdbcEhrClientTest` 통과 |
| 2 ✅ | V9(스테이징·dry_run), 동기화에 스테이징·코드 검증·dry-run·보관 정리, 관리자 API `?dryRun=true` | `EhrSyncServiceTest` 확장 통과 |
| 2-1 ✅ | E-13: `applyEmployee`에서 매칭 계정이 없고 `RETIRED`면 건너뜀(dry-run 예정 건수도 같은 규칙), E-10: 재직자끼리 `login_id`가 겹치면 그 사람들만 건너뛰고 메시지에 건수 | `EhrSyncServiceTest`에 퇴직자 미생성·기존 계정 퇴직 회수·`login_id` 중복 케이스 추가 |
| 2-2 ✅ | E-14: V21(`app_user_affiliation`, 이메일 유일 인덱스), 동기화를 이메일로 묶은 사람(`EhrPerson`) 단위로, 소관 팀장은 소속 전체, 응답에 `affiliations` | `EhrPersonTest`, `EhrSyncServiceTest` 겸직 7건, `AccessPolicyTest` |
| 3 ✅ | `docs/api.md`(관리자 API `dryRun`), `features.md` 8장, `design.md` 8장, `backend/CLAUDE.md`(e-HR 설정) | 문서 갱신, 전체 테스트·lint·typecheck |
| 4 | 운영 전환 절차(§6) | dry-run 결과 확인 후 반영 |

- **1단계 완료 (2026-12-10)**: `mariadb-java-client`·`testcontainers-mariadb`, `EhrProperties.db/mapping`, `StatusCodeMapper`, `JdbcEhrClient`(`ehr.client=db`). 조회 SQL·재직상태 매핑은 `application.yaml`에 조사 노트 초안대로 넣었다. 모르는 재직 코드는 지금은 조회 실패(`FAILED`)로 처리하고, 2단계에서 스테이징 검증(`ABORTED`)으로 옮긴다. 테스트: `StatusCodeMapperTest` 6건, `JdbcEhrClientTest` 10건, 백엔드 전체 330건 통과
- **2단계 완료 (2026-12-10)**: V9(`ehr_stg_dept`·`ehr_stg_employee`, `ehr_sync_run.dry_run`), `EhrStagingStore`, 동기화에 스테이징 → 검증 → dry-run → 보관 정리. 모르는 재직 코드는 클라이언트가 원본 코드와 `status=null`로 넘기고 동기화가 `ABORTED`로 멈춘다. 필수값(사번·이름·부서코드)이 빈 행은 `max(abort-if-invalid-over 5, 전체×1%)` 이하면 건너뛰고 넘으면 중단, 사번 중복은 중단. 예정 건수는 별도 JSONB 대신 기존 건수 칸을 쓴다. 관리자 API `?dryRun=true`. 테스트: `EhrSyncServiceTest` 8건 추가(35건), 백엔드 전체 338건 통과
- **2-1단계 완료 (2026-12-13)**: 맞는 계정이 없을 때의 판단을 `whenNoAccount`로 모아 반영·dry-run이 같이 쓴다. E-13 퇴직자는 생성하지 않고(`계정 없는 퇴직자 N명 생성 안 함`), 사번 없는 기존 계정이 로그인 계정으로 맞으면 지금처럼 회수한다. E-10은 검증 단계에서 로그인 계정(공백·대소문자 무시)으로 묶어, 겹친 퇴직자 행은 로그인 계정을 지우고(계정 가로채기 방지), 재직자가 2명 이상 겹치면 그 사번은 사번 매칭만 하고 생성·로그인 연결은 하지 않는다(`로그인 계정 중복 N명 제외`, 실패로 세지 않음). 테스트: `EhrSyncServiceTest` 3건 추가(38건), 기존 `partialFailure`는 로컬 username 충돌 시나리오로 바꿈
- **3단계 완료 (2026-12-13)**: `design.md` 8장(DB 연동 방식, 휴직 미지원, E-2·E-8·E-10·E-13), `features.md` 8장·아직 없는 기능, `backend/CLAUDE.md`(e-HR 설정·환경변수), 루트 `CLAUDE.md` 보안 제약(휴직 미반영 명시). `api.md`는 PR #8에서 반영
- 0단계는 IT 회신이 필요하다. 1~2단계는 **Testcontainers MariaDB에 가상 e-HR 스키마**를 만들어 먼저 개발하고, 조사 결과가 나오면 SQL·매핑만 바꾼다.
- 화면은 이번 범위 밖이다(동기화 이력·역할 지정 화면은 5단계 관리자 콘솔).
