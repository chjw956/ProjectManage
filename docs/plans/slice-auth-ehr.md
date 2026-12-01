# 슬라이스: 권한 관리 + e-HR 연동

- 참고: `docs/design.md` 8장 권한·보안, 5장 Member / `CLAUDE.md` 보안 제약 / `backend/CLAUDE.md` 테스트 필수 케이스
- 적용 스킬: `db-migration`, `history-logging`, `feature-slice`
- 상태: **구현 완료 (2026-11-26)** — 테스트 결과와 설계 대비 차이는 §11
- 진행 방식: 단계마다 `./mvnw test` 통과 → 다음 단계

---

## 0. 요약

| 항목 | 결정 |
| --- | --- |
| 권한의 기준 | `project_member`(활성 참여)를 유지한다. e-HR은 **보조 신호**로만 쓴다 |
| e-HR 동기화 | 매일 1회 배치(`@Scheduled`)로 사번·이름·부서·직급·재직상태를 로컬 `app_user`에 반영한다 |
| 요청 시 재직상태 확인 | **동기화된 로컬 `app_user`만 읽는다. 요청 중에 e-HR을 호출하지 않는다.** e-HR 장애 시에도 마지막 동기화 값으로 계속 동작한다 |
| 퇴사·휴직 | 모든 활성 참여의 `left_at`을 동기화일로 채워 권한을 회수하고, 타임라인 `MEMBER_CHANGED`(AUTO)를 남긴다 |
| 부서 이동 | 권한은 그대로 두고 참여 사업 PM에게 알린다 |
| 팀장 | 소관 부서 사업을 **조회만** 할 수 있다. 저장하지 않고 요청 시 계산한다 |
| 기밀 사업 | 참여자는 전체, 소관 팀장·관리자는 이름·상태만, 그 외에는 목록에도 나오지 않는다 (D1, D9) |
| 대외비 | 일반 사업과 같은 규칙. **추후 기준이 정해지면 분리한다** (D7) |
| 파일 접근 | `/api/files/stream`, OnlyOffice `/config`도 사업 권한으로 검사한다. OnlyOffice 서버 호출(문서 다운로드·저장 콜백)은 JWT 서명으로 검증한다 |
| 연동 방식 | 아직 모름 → `EhrClient` 인터페이스 + `FakeEhrClient`로 먼저 만든다. 실제 구현은 IT 회신(§9) 이후 |

---

## 1. 현재 상태 (코드 확인 결과)

| 위치 | 현재 | 문제 |
| --- | --- | --- |
| `auth/ProjectAccessChecker` | `checkRead`, `checkWrite`가 비어 있음(항상 통과) | 모든 사용자가 모든 사업을 읽고 쓸 수 있다 |
| `ProjectService.listProjectSummaries()` | `projectRepo.findAll()` | 목록에 권한 필터와 기밀 마스킹이 없다 |
| `ProjectService.createProject()` | 권한 검사 없음, 등록자가 참여자로 들어가지 않음 | 등록한 사람이 자기 사업을 못 보게 된다 |
| `SecurityConfig` (local) | 모든 요청을 `dev-user`로 인증 | `app_user`에 `dev-user`가 없어서, 실제 검사로 바꾸면 local에서 모든 요청이 403이 된다 |
| `GlobalExceptionHandler` | `@ExceptionHandler(Exception.class)`가 `AccessDeniedException`까지 잡음 | 권한 거부가 403이 아니라 **500**으로 나간다 |
| `app_user` | `username, display_name, email, dept`(부서명) | 사번, 부서코드, 직급·직책, 재직상태가 없다 |
| `project` | 주관 부서 컬럼 없음 | 팀장 조회 범위를 판정할 기준이 없다 |
| `project.security_level` | `NORMAL / CONFIDENTIAL / SECRET` | `SECRET` = 기밀, `CONFIDENTIAL` = 대외비로 본다 |
| `/api/files/stream`, `/api/v1/onlyoffice/config` | fileKey(UUID)만 확인 | 키가 유출되면 권한 밖 파일을 읽을 수 있다 |
| `/api/v1/onlyoffice/callback` | 서명 없는 본문의 `url`에서 파일을 받아 NAS에 덮어씀 | 누구나 임의 내용으로 NAS 파일을 덮어쓸 수 있다 |
| `HistoryRecorder` | `source`를 항상 `MANUAL`로 기록 | 배치 회수 이벤트를 `AUTO`로 남길 방법이 없다 |

`checkRead`/`checkWrite` 호출부는 이미 `ProjectService`, `TaskService`, `MilestoneService`, `IssueService`, `NasService`에 있다. 시그니처를 유지하고 내부만 바꾼다.

---

## 2. 권한 모델

### 2.1 판정에 쓰는 신호

| 신호 | 출처 | 저장 위치 |
| --- | --- | --- |
| 활성 참여자 여부·역할 | 사람(PM 초대) | `project_member` (`left_at IS NULL OR left_at > today`) |
| 재직상태 | e-HR 배치 | `app_user.employment_status` (`ACTIVE`, `LEAVE`, `RETIRED`) |
| 소속 부서 | e-HR 배치 | `app_user.dept_code` |
| 팀장 여부 | e-HR 배치(직책) | `app_user.is_dept_head` (§9 Q6 회신에 따라 매핑) |
| 전역 역할 | 시스템 관리자가 지정 | `app_user_role` (`ADMIN`, `FINANCE`, `GOV_MANAGER`) |
| 사업 주관 부서 | 사업 등록 시 등록자 부서 | `project.owner_dept_code` (신규) |

**재직상태는 매 요청 확인하되, 동기화된 로컬 `app_user`를 읽는다.** 요청 처리 중에는 e-HR을 호출하지 않는다.

- e-HR이 장애 나면 그날 배치만 `FAILED`로 남는다. 플랫폼은 마지막으로 동기화된 값으로 계속 동작한다.
- 회수는 `left_at`(배치)과 재직상태 확인(요청 시), 두 겹으로 막는다. 재직상태가 `ACTIVE`가 아니면 `left_at`이 비어 있어도 거부한다.

### 2.2 조회 범위 (`ProjectScope`)

먼저 맞는 항목이 적용된다.

| # | 조건 | 범위 |
| --- | --- | --- |
| 1 | 사용자 없음(미등록 계정) 또는 재직상태 ≠ `ACTIVE` | `NONE` |
| 2 | 활성 참여자 | `FULL` |
| 3 | 팀장 + 사업 주관 부서 = 본인 부서 | 기밀이면 `MASKED`, 아니면 `FULL_READ` |
| 4 | `GOV_MANAGER` + 정부사업 | 기밀이면 `MASKED`, 아니면 `FULL_READ` |
| 5 | `ADMIN` | 기밀이면 `MASKED`, 아니면 `FULL_READ` |
| 6 | 그 외 | `NONE` |

| 범위 | 목록 | 사업 홈·하위 리소스 | 쓰기 |
| --- | --- | --- | --- |
| `FULL` | 전체 | 조회 가능 | 역할에 따라 (§2.3) |
| `FULL_READ` | 전체 | 조회 가능 | 불가 |
| `MASKED` | `projectId`, `name`, `statusSignal.status`만 (`masked: true`) | 403 | 불가 |
| `NONE` | 나오지 않음 | 403 | 불가 |

- 기밀(`SECRET`): 참여자는 전체, 소관 팀장·관리자(`ADMIN`, 정부사업이면 `GOV_MANAGER`)는 이름·상태만, 그 외에는 목록에서도 보이지 않는다. (D1, D9)
- 대외비(`CONFIDENTIAL`): 지금은 일반 사업과 같은 규칙이다. **추후 기준이 정해지면 분리한다.** (D7)

### 2.3 쓰기·관리 권한

| 동작 | 허용 |
| --- | --- |
| `checkRead` | 범위 `FULL` 또는 `FULL_READ` |
| `checkWrite` (업데이트·이슈·Task·마일스톤·NAS 파일) | 활성 참여자 중 `PM`, `MEMBER` |
| `checkManage` (참여자 초대·제외, 결정 확정, 사업 정보 수정 — 해당 API는 후속 슬라이스) | 활성 참여자 중 `PM` |
| `APPROVER`, `EXTERNAL` | 조회만 (D2) |
| `ADMIN` | 설정·권한 관리. 사업 내용은 수정하지 않는다 |
| 사업 등록 | 재직 중인 모든 사용자. 등록자가 `PM`으로 자동 등록되고, 주관 부서는 등록자 부서가 된다 (D3) |

### 2.4 예산 금액 조회

조회 범위가 `FULL` 또는 `FULL_READ`이면서 아래 중 하나에 해당하면 `canViewBudgetAmount = true`다.

- 해당 사업의 활성 `PM` 또는 `APPROVER`
- 전역 역할 `FINANCE`
- 전역 역할 `GOV_MANAGER` + 정부사업

그 외 사용자는 금액이 `null`, `amountMasked: true`로 나가고 집행률만 받는다. 집행률은 마스킹 전에 원 금액으로 계산한다(계획 총액 0이면 `null`, calc-rules §5).

> 예산 API(F11)는 아직 없다. 이 슬라이스에서는 `canViewBudgetAmount`와 `BudgetAmountMasker`(응답 변환 헬퍼)를 만들고 테스트한다. 예산 슬라이스는 이 헬퍼를 거쳐서만 금액을 반환한다.

---

## 3. 데이터 모델 (V4 마이그레이션)

기존 V1\~V3는 수정하지 않는다. PK 이름은 기존 테이블 관례(`{테이블}_id`)를 따른다.

| 변경 | 내용 |
| --- | --- |
| `app_user` 컬럼 추가 | `emp_no`(UNIQUE, NULL 허용), `dept_code`, `rank_name`, `position_code`, `is_dept_head`, `employment_status`(CHECK), `ehr_synced_at` |
| `project` 컬럼 추가 | `owner_dept_code` (NULL이면 팀장 조회 대상 아님) |
| `dept` 신규 | `dept_code` PK, `dept_name`, `parent_dept_code`, `active` |
| `app_user_role` 신규 | 전역 역할 (`ADMIN`, `FINANCE`, `GOV_MANAGER`), `(user_id, role)` UNIQUE |
| `ehr_sync_run` 신규 | 동기화 실행 이력: 상태(`RUNNING`, `SUCCESS`, `FAILED`, `ABORTED`), 건수, 메시지 |
| `ehr_change_log` 신규 | 사용자 단위 변경(before/after JSONB). 사업 변경이 아니라서 timeline_event에 넣지 않는다 |
| `notification` 신규 | 앱 내 알림 (`MEMBER_DEPT_CHANGED`, `PM_REVOKED`) |

- 팀장 여부와 조회 범위는 저장하지 않는다. `app_user`의 현재 값으로 요청 시 계산한다.

### 3.1 local 시드 (가상 데이터)

| 계정 | 이름 | 역할 | 용도 |
| --- | --- | --- | --- |
| `kminj` | 김민준 | ERP·기밀 사업 PM, AI 사업 참여자 | PM 시점 (local 기본 사용자) |
| `parkth` | 박태현 | ERP 사업 MEMBER | 참여자 시점 |
| `choisj` | 최수진 | 디지털혁신팀 팀장 (`is_dept_head`) | 팀장 시점: ERP는 전체 조회, 기밀 사업은 이름·상태만 |
| `jungha` | 정하늘 | 참여 없음 | 비참여자 시점: 목록이 비어 있음 |
| `hanyr` | 한예린 | 퇴사(`RETIRED`), ERP 참여 이력(`left_at` 있음) | 퇴사자 시점: 전부 403 |
| `lseoy` | 이서연 | AI 사업 PM, `GOV_MANAGER` | 정부사업 관리자 시점 |

사업: 기존 ERP(사내, 디지털혁신팀 주관), AI(정부, 연구지원팀 주관) + 신규 **가상 기밀 사업** 1개(디지털혁신팀 주관, 참여자 `kminj`만).

---

## 4. e-HR 연동 설계

### 4.1 인터페이스

```java
public interface EhrClient {
    List<EhrEmployee> fetchAllEmployees();
    List<EhrDept> fetchAllDepts();
}

public record EhrEmployee(String empNo, String loginId, String name, String email,
                          String deptCode, String deptName, String rankName,
                          String positionCode, boolean deptHead,
                          EmploymentStatus status) {}
public record EhrDept(String deptCode, String deptName, String parentDeptCode, boolean active) {}
```

- 전체 스냅샷 방식으로 시작한다. 변경분 API가 있으면 나중에 추가한다.
- e-HR 코드값 → `EmploymentStatus` 변환은 구현체 안에서만 한다.
- **`EhrClient`는 동기화 배치(`EhrSyncService`)에서만 쓴다.** 권한 검사·조회 API는 `EhrClient`에 의존하지 않는다.

### 4.2 구현체

| 구현 | 활성 조건 | 용도 |
| --- | --- | --- |
| `FakeEhrClient` | `ehr.client=fake` (local, 테스트) | 메모리 목록. local에서는 시드와 같은 가상 인원으로 채운다 |
| 실제 구현 (REST/DB 뷰/파일 중 하나) | `ehr.client=...` | §9 회신 후. 사내망 주소만 허용 |
| 없음 | `ehr.client=none` (기본) | `ehr.sync.enabled=false`. 운영은 실제 구현 전까지 배치를 끈다 |

### 4.3 동기화 절차 (`EhrSyncService.sync()`)

```
매일 02:00 Asia/Seoul (ehr.sync.cron)
1. 6시간 이내 RUNNING 실행이 있으면 건너뜀 → ehr_sync_run(RUNNING) 생성
2. depts, employees 조회 — 예외 발생 시 FAILED, DB 변경 없음 (플랫폼은 기존 데이터로 계속 동작)
3. 안전장치 → 걸리면 ABORTED, DB 변경 없음
   - 사원 목록이 비어 있음
   - 직전 SUCCESS 대비 건수가 abort-if-shrink-ratio(30%) 이상 감소
   - 이번 회차 신규 회수(ACTIVE → 비ACTIVE)가 max(abort-if-revoke-over(10), 재직자 × abort-if-revoke-ratio(3%)) 초과
4. dept upsert
5. 사원별(사용자마다 별도 트랜잭션): emp_no → 없으면 username = loginId 로 app_user 매칭
   - 없음: app_user 생성 (참여 권한 없음)
   - 값이 다름: 갱신 + ehr_change_log
   - ACTIVE → LEAVE/RETIRED: 권한 회수 (§4.4)
   - 부서코드 변경: PM 알림 (§4.5)
6. e-HR 목록에 없는 기존 사용자는 바꾸지 않고 "미매칭 N명"을 기록
7. SUCCESS (일부 사용자 실패 시 메시지에 실패 건수)
```

- 관리자 수동 실행: `POST /api/v1/admin/ehr-sync`, 이력 조회: `GET /api/v1/admin/ehr-sync/runs` (`ADMIN`만)
- 분산 락(ShedLock 등)은 새 의존성이라 넣지 않는다. 1번의 RUNNING 검사로 중복 실행을 막는다.

### 4.4 퇴사·휴직 → 권한 회수

- 활성 `project_member` 전부에 `left_at = 동기화일`. 행은 지우지 않는다.
- 사업마다 `HistoryRecorder.recordAuto(..., "MEMBER_CHANGED", "{이름} 참여 종료 (e-HR: 퇴사|휴직)", before, after, reason="e-HR 재직상태 변경: ACTIVE → RETIRED", "MEMBER", memberId)`. `source = AUTO`, 작성자 `system`.
- 회수된 사람이 그 사업의 **유일한 활성 PM**이었으면 `PM_REVOKED` 알림. 받는 사람은 주관 부서 팀장이고, 팀장이 없으면 `ADMIN`이다.
- 복직(LEAVE → ACTIVE)이어도 참여를 자동으로 되살리지 않는다. PM이 다시 초대한다 (D4).

### 4.5 부서 이동 → PM 알림

- 이동한 사용자가 활성 참여 중인 사업마다, 본인을 뺀 활성 PM에게 `MEMBER_DEPT_CHANGED` 알림을 보낸다. 받을 PM이 없으면(본인이 유일한 PM) 주관 부서 팀장, 그다음 `ADMIN`에게 보낸다.
- 권한과 타임라인은 바꾸지 않는다.
- 알림 API: `GET /api/v1/notifications?unread=true`, `PATCH /api/v1/notifications/{id}/read`. 화면은 후속 슬라이스 (D5).

---

## 5. 권한 검사 구현

### 5.1 구성

```
auth/
├─ CurrentUserProvider     SecurityContext username → 로컬 app_user + 전역 역할 (e-HR 호출 없음)
├─ AccessPolicy            순수 함수: UserContext × ProjectAccessInfo → ProjectScope, 쓰기·관리·금액 권한
├─ ProjectAccessChecker    checkRead / checkWrite (기존), checkManage / canViewBudgetAmount / scopeOf / checkAdmin / requireActiveUser (신규)
├─ BudgetAmountMasker      금액 마스킹 + 집행률 (예산 슬라이스에서 사용)
├─ MeController            GET /api/v1/me (현재 사용자 확인용)
└─ ehr/                    EhrClient, FakeEhrClient, EhrSyncService, 스케줄러, 관리자 API
notify/                    Notification, NotificationService, 알림 API
```

- 존재하지 않는 사업은 404, 사업은 있는데 권한이 없으면 403 (D6, api.md 현행 유지).
- `GlobalExceptionHandler`에 `AccessDeniedException` → 403 ProblemDetail을 추가한다.

### 5.2 목록 API (`GET /api/v1/projects`)

- `scopeOf`로 한 번에 판정 → `NONE` 제외 → `MASKED`는 상태 신호만 계산하고 나머지 필드는 `null`, `reasons`는 빈 배열, `masked: true`.
- `ProjectSummaryResponse`: `masked` 추가, `progress`/`openIssueCount` nullable. api.md를 먼저 고친다.
- 프론트: `gen:api` → 대시보드 카드가 `masked`면 이름·상태만 표시하고 이동 링크·이슈 버튼을 숨긴다.

### 5.3 local 프로필 사용자 전환

- `local.dev-user`(기본 `kminj`)로 인증하고, `X-Dev-User` 헤더가 있으면 그 사용자로 바꾼다.
- **local 프로필의 필터 체인에만 등록한다.** 다른 프로필에서는 헤더를 읽는 코드가 아예 없다 → 테스트로 확인한다.

### 5.4 파일 접근·OnlyOffice

| 호출자 | 경로 | 검사 |
| --- | --- | --- |
| 브라우저 | `GET /api/files/stream?key=` | 키에 연결된 사업 `checkRead` |
| 브라우저 | `GET /api/v1/onlyoffice/config?key=&mode=` | `view` → `checkRead`, `edit` → `checkWrite`. 응답 설정 전체에 JWT(`token`)를 서명해 붙인다 |
| OnlyOffice 서버 | `GET /api/files/stream?key=` | `Authorization: Bearer <JWT>` 서명 검증. 페이로드에 URL이 있으면 같은 키인지 확인 |
| OnlyOffice 서버 | `POST /api/v1/onlyoffice/callback?key=` | 본문 `token` 또는 `Authorization` JWT 서명 검증. **서명된 페이로드의 값만 사용**(`key` 일치, `status`, `url`). 다운로드 URL은 `onlyoffice.server-url`과 같은 호스트만 허용 |

- `NasFileRegistry`에 키별 `projectId`를 함께 저장한다.
- JWT는 HS256, JDK `javax.crypto.Mac` + Jackson 3으로 구현한다. **새 의존성 없음.**
- 비밀키: `onlyoffice.jwt-secret`(32바이트 이상). 비어 있으면 OnlyOffice 서버 요청을 모두 거부한다(fail-closed).
- `compose.yaml`의 OnlyOffice를 `JWT_ENABLED=true`, `JWT_SECRET=${ONLYOFFICE_JWT_SECRET}`로 바꾼다. 값은 `backend/.env`와 `application-local.yml`에 두고 커밋하지 않는다.
- `!local` 보안 설정에서 `/api/files/stream`, `/api/v1/onlyoffice/callback`은 Spring Security 인증을 열고(`permitAll`), 위 표의 검사를 애플리케이션에서 한다. 사용자도 JWT도 없으면 403.

---

## 6. 테스트 계획

### 6.1 `AccessPolicyTest` (순수 단위)
- 활성 PM → `FULL`, 쓰기·관리 가능 / MEMBER → 쓰기만 / APPROVER·EXTERNAL → 조회만
- `left_at = 오늘` → 참여 아님 / `left_at = 내일` → 참여 중
- 비참여자 + 일반 → `NONE` / 재직상태 `LEAVE`·`RETIRED` → 참여자·ADMIN이어도 `NONE` / 미등록 사용자 → `NONE`
- 팀장 + 주관 부서 일치 → `FULL_READ`, 쓰기 거부 / 불일치 → `NONE` / 팀장 아님 + 같은 부서 → `NONE` / 주관 부서 없음 → `NONE`
- `GOV_MANAGER` + 정부사업 → `FULL_READ` / + 사내사업 → `NONE`
- 기밀: 참여자 → `FULL` / 소관 팀장 → `MASKED` / ADMIN → `MASKED` / 무관한 사용자 → `NONE`
- 대외비 = 일반과 같은 결과
- 예산 금액: PM·APPROVER 가능 / MEMBER 불가 / FINANCE + 조회 범위 가능 / FINANCE + 범위 없음 불가 / GOV_MANAGER 정부사업만 / 팀장 불가 / 기밀 마스킹 대상 불가

### 6.2 `BudgetAmountMaskerTest`
- 권한 있음 → 금액(백만원) + 집행률 / 권한 없음 → 금액 `null`, `amountMasked`, 집행률은 같음 / 계획 0 → 집행률 `null`

### 6.3 서비스 통합 (Testcontainers)
- `ProjectAccessCheckerTest`: 비참여자·퇴사자·팀장·기밀 시나리오, 존재하지 않는 사업 404
- `ProjectServiceTest`: 목록에서 사용자별 보이는 사업 집합, 기밀 마스킹 행, 등록자 자동 PM
- `IssueServiceTest`: 비참여자 조회 거부, 기밀 사업 이슈 차단 (기존 TODO)
- `NasServiceTest`: 다른 사업 사용자의 파일 키 접근 거부, edit 모드는 쓰기 권한 필요

### 6.4 웹 계층
- `LocalDevUserFilterTest`: local 프로필에서 `X-Dev-User`로 사용자 전환
- `DevUserHeaderIgnoredTest`: 기본 프로필에서 `X-Dev-User`만 보내면 401, 인증 사용자 + 헤더면 인증 사용자 그대로
- `GlobalExceptionHandler`: `AccessDeniedException` → 403 ProblemDetail
- `OnlyOfficeJwtTest`: 서명·검증 왕복, 위조 서명·다른 키·만료·빈 비밀키 거부
- `OnlyOfficeControllerTest`: 서명 없는 콜백 거부, 키 불일치 거부, 허용 외 호스트 URL 거부, 정상 콜백 저장

### 6.5 `EhrSyncServiceTest` (FakeEhrClient + Testcontainers)
- 신규 생성(권한 없음), 이름·직급 변경(change_log만), 퇴사·휴직 회수 + `MEMBER_CHANGED`(AUTO), 이미 종료된 참여 유지, 복직 미복구
- 유일 PM 퇴사 → 팀장 `PM_REVOKED` / 부서 이동 → PM 알림, 권한 유지 / PM 본인 이동 → 팀장 알림
- 멱등(두 번째 실행 변경 0), 미매칭 기록
- 안전장치(빈 목록·급감·대량 퇴사) → `ABORTED`, 변경 없음
- **e-HR 장애(예외) → `FAILED`, 사용자 데이터 그대로, 권한 검사 계속 동작**
- RUNNING 중복 실행 건너뜀 / 한 사용자 실패 시 나머지 반영

---

## 7. 단계별 작업

| 단계 | 내용 |
| --- | --- |
| 1 | `AccessPolicy`, `BudgetAmountMasker` + 단위 테스트 |
| 2 | `V4__auth_ehr.sql`, 엔티티·리포지토리, 시드 보강 |
| 3 | `CurrentUserProvider`, `ProjectAccessChecker` 교체, `ProjectService` 목록·등록, 403 처리, local 사용자 전환, `/api/v1/me`, 기존 테스트 보강 |
| 4 | 파일 접근 권한, OnlyOffice JWT, compose 설정 |
| 5 | `EhrClient`, `FakeEhrClient`, `EhrSyncService`, 스케줄러, 관리자·알림 API |
| 6 | `docs/api.md` → 프론트 `gen:api`, 대시보드 마스킹 카드, OnlyOffice `token` 전달, 프론트 테스트 |
| 7 | `CLAUDE.md` 보안 제약, `docs/design.md` 8장, `backend/CLAUDE.md` 갱신 |

설정 (`application.yaml` 기본값, local은 `application-local.yml`에서 덮어씀):

```yaml
local:
  dev-user: kminj
ehr:
  client: none            # local: fake
  sync:
    enabled: false        # local: true
    cron: "0 0 2 * * *"
    abort-if-shrink-ratio: 0.3
    abort-if-revoke-over: 10
    abort-if-revoke-ratio: 0.03
onlyoffice:
  jwt-secret: ${ONLYOFFICE_JWT_SECRET:}
```

---

## 8. 범위 밖 · 위험

| 항목 | 내용 |
| --- | --- |
| SSO | `!local`은 아직 httpBasic. AD/LDAP SSO 슬라이스에서 교체. 이 슬라이스는 "username = AD 계정"만 전제한다 |
| 파일 키 수명 | `NasFileRegistry`는 메모리 맵이라 키가 만료되지 않는다(재시작 시 초기화). 권한 검사는 들어갔으므로 만료는 후속 과제 |
| 감사 로그(조회 이력) | 별도 슬라이스 |
| 메일·메신저 발송 | 앱 내 알림 테이블까지만 |
| 잘못된 e-HR 데이터 | §4.3 안전장치 + 회수는 `left_at`이라 되돌릴 수 있다. 관리자 복구 API는 제외 (D8) |
| `FINANCE` 조회 범위 | `FINANCE`는 금액 열람 권한일 뿐 조회 범위를 주지 않는다. 재무가 전 사업을 봐야 하면 후속 결정 |

---

## 9. IT 부서 요청 질문 목록 (e-HR 연동)

### A. 연동 방식·접속
1. 제공 가능한 연동 방식은 무엇인가요? (REST API / DB 뷰·읽기 전용 계정 / 정기 파일(CSV 등) 전송 / 기타)
2. 사번과 AD 로그인 계정(sAMAccountName 등)의 매핑을 e-HR에서 받을 수 있나요? 아니면 AD에서 따로 조회해야 하나요? 겸직·복수 계정이 있나요?
3. 퇴사자 데이터가 조회 결과에 포함되나요? 포함된다면 퇴사 후 얼마 동안 남아 있나요?
4. 접속 주소(사내망 호스트·포트), 인증 방식(서비스 계정, API 키, mTLS, DB 계정), 방화벽 신청 절차와 소요 기간은 어떻게 되나요?
5. 개발·검증용 테스트 환경(가상 데이터)이 있나요? 운영 데이터만 있다면 개발 중 어떤 범위까지 써도 되나요?

### B. 데이터 항목·코드
6. "팀장"을 판정할 필드는 무엇인가요? (직책코드 / 부서장 여부 플래그 / 부서 테이블의 부서장 사번) 팀장 대행·겸직은 어떻게 표시되나요?
7. 부서 계층(상위 부서코드)을 받을 수 있나요? 본부장·실장도 하위 부서 사업을 조회해야 한다면 계층이 필요합니다.
8. 재직상태 코드값 전체 목록과 의미를 알려 주세요. (재직, 휴직 종류별, 정직, 파견, 퇴사 예정, 퇴사 등) 우리는 이 값을 ACTIVE / LEAVE / RETIRED로 매핑합니다.
9. 퇴사일·휴직 시작일이 미래 날짜로 미리 등록되나요? 미리 등록된다면 어느 시점에 상태가 바뀌나요?
10. 부서 개편 때 부서코드가 바뀌나요, 아니면 이름만 바뀌나요? 폐지 부서는 어떻게 표시되나요?
11. 직급과 직책은 별도 필드인가요? 코드 체계표를 받을 수 있나요?
12. 협력사·외주 인력, 계약직도 e-HR에 있나요? (`EXTERNAL` 참여자 매칭용)

### C. 갱신 주기·운영
13. 데이터는 언제 확정되나요? (인사 발령이 반영되는 시각) 배치는 몇 시에 돌리는 것이 좋나요?
14. 전체 스냅샷 외에 변경분(마지막 수정 시각 이후) 조회가 가능한가요?
15. 한 번에 조회할 수 있는 건수 제한, 호출 빈도 제한, 점검 시간이 있나요?
16. e-HR 장애나 데이터 오류 시 연락 창구와 공지 방법은 어떻게 되나요?
17. 퇴사 즉시 회수가 필요하다면(배치 대기 없이) 퇴사 이벤트 알림(웹훅·메시지)을 받을 수 있나요?

### D. 보안·규정
18. 개인정보 중 우리가 받아도 되는 최소 항목은 무엇인가요? (사번·이름·부서·직급·직책·재직상태 외에는 받지 않을 예정)
19. 동기화한 인사 정보의 보관 기간과 퇴사자 정보 파기 기준은 어떻게 되나요?
20. 연동 계정과 접속 정보의 보관 방식(정보보안 규정)과 승인 절차는 어떻게 되나요?
21. 재무·정부사업 관리자(연구지원)를 부서코드나 AD 그룹으로 식별할 수 있나요? 아니면 시스템 관리자가 직접 지정해야 하나요?

---

## 10. 결정 사항

| ID | 질문 | 결정 |
| --- | --- | --- |
| D1 | 기밀 사업 노출 범위 | 참여자는 전체, 소관 팀장·관리자는 이름·상태만, 그 외에는 목록에도 나오지 않음 ✅ |
| D2 | `EXTERNAL` 참여자 권한 | 조회만. 로그인 방식은 SSO 슬라이스에서 확정 (추천안) |
| D3 | 사업 등록 권한 | 재직 중인 모든 사용자, 등록자가 PM으로 자동 등록, 주관 부서 = 등록자 부서 (추천안) |
| D4 | 복직 시 참여 복구 | 자동 복구하지 않음, PM이 다시 초대 (추천안) |
| D5 | 알림 화면 | 이번에는 API만, 헤더 배지는 notify 슬라이스 (추천안) |
| D6 | 권한 없는 사업의 응답 코드 | api.md 현행대로 403/404 구분 (추천안) |
| D7 | 대외비 규칙 | 일반 사업과 같은 규칙. 추후 기준이 정해지면 분리 ✅ |
| D8 | 잘못 회수된 권한 복구 | 관리자 "회수 되돌리기" API는 제외. PM이 다시 초대 (추천안) |
| D9 | `ADMIN`의 기밀 사업 조회 | 이름·상태만 ✅ |

---

## 11. 구현 결과 (2026-11-26)

### 테스트

| 구분 | 결과 |
| --- | --- |
| 백엔드 `./mvnw test` | 184건 통과 (신규: AccessPolicy 35, BudgetAmountMasker 5, ProjectAccessChecker 12, DevUserHeaderIgnored 2, LocalProfileSeedAccess 9, OnlyOfficeJwt 8, OnlyOfficeAccess 15, EhrSyncService 19, NotificationService 2, 기존 테스트 보강) |
| 프론트 `npm test` / `lint` / `typecheck` | 101건 통과 / 통과 / 통과 |

### 설계 대비 차이·추가

- `GlobalExceptionHandler`: 권한 거부가 500으로 나가던 문제를 고쳐 403 ProblemDetail로 응답한다.
- `HistoryRecorder.recordAuto(...)` 추가: e-HR 회수 이벤트는 `source = AUTO`, 사유 필수, 작성자는 `system`(관리자 수동 실행 시 관리자 계정).
- `EhrEmployee`에 `email`(선택)을 추가했다. app_user.email이 NOT NULL이라 신규 생성 시 필요하다. 없으면 빈 문자열.
- `GET /api/v1/me` 추가: 헤더 무시·사용자 전환 테스트와 화면의 현재 사용자 표시용.
- 저장 콜백의 다운로드 호스트 허용 목록: `onlyoffice.allowed-download-hosts` (비우면 `server-url`의 호스트만).
- `compose.yaml`은 `JWT_SECRET=${ONLYOFFICE_JWT_SECRET:-}`로 두었다. 값이 없어도 postgres만 띄우는 명령은 깨지지 않지만, 문서 편집은 비밀키를 설정해야 동작한다(fail-closed).
- `ProjectService.listProjects()`(사용하지 않던 전체 조회) 삭제.

### 코드 리뷰 반영 (2026-11-29)

| # | 문제 | 조치 |
| --- | --- | --- |
| 1 | 브라우저 설정 토큰으로 다른 파일(기밀 사업 포함) 스트리밍 가능 | 문서 서버 다운로드는 서명된 `url`의 `key`가 요청 키와 정확히 같을 때만 허용 (설정 토큰·접두사 일치 거부) |
| 2 | `exp` 없는 토큰이 영구 유효 | 서명 시 `iat`·`exp` 추가 (설정 토큰 8시간), 검증 시 `exp` 필수 |
| 3 | 조회 이후 예외 시 RUNNING으로 남아 6시간 동안 동기화 차단 | 조회 이후 전 단계를 감싸 FAILED로 종료, 6시간 지난 RUNNING은 FAILED로 정리 |
| 4 | 배치·수동 실행 동시 진입 | V5: `status = 'RUNNING'` 부분 유일 인덱스. 충돌 시 실행 중인 회차를 돌려주고 건너뜀 |
| 5 | 투입일이 미래인 참여자에게 즉시 권한 | `MemberPeriod.joinedAt` 추가, 활성 = 투입일 ≤ 오늘 < 이탈일. 퇴사 회수는 투입 예정 참여도 종료 |
| 6 | 인증 없이 키 존재 여부 확인 가능 (404/403 차이) | 토큰 검증을 키 조회보다 먼저 |
| 7 | 관리자 수동 실행 시 자동 이벤트 작성자가 관리자 | `recordAuto` 작성자를 항상 `system`으로 |
| 8 | api.md에 `allowed-download-hosts` 누락 | api.md JWT 규칙·허용 호스트 추가 |
| 9 | 프론트 OnlyOffice 설정 타입을 손으로 작성 | 생성 타입 `OnlyOfficeConfigResponse`·생성 클라이언트 `getConfig` 사용 |
| 10 | 스트리밍 호출자 분기가 컨트롤러에 있음 | `OnlyOfficeService.resolveStreamPath`로 이동 |

### OnlyOffice 저장 문제·화면 개선 (2026-11-29)

- 원인: 강제 저장이 꺼져 있어 저장 버튼(Ctrl+S)이 파일에 쓰지 않았고(닫은 뒤 약 10초 후에만 저장), `document.key`를 파일 키로 다시 써서 저장 전 캐시가 뜰 수 있었다.
- 조치: `customization.forcesave = true` + status 6 저장, 편집 세션 키(`DocumentSessions`), 콜백 status별 처리·INFO 로그.
- 편집기: 한국어(`ko`, `ko-KR`), 로그인 사용자 이름 표시. 모두 서명된 설정에 포함.
- 화면: 파일 이름을 누르면 읽기 전용으로 열고, 상단 "편집하기"로 편집 모드 전환. 편집 권한이 없으면(403) 읽기 전용 유지 + 안내. 상단에 NAS 경로와 복사 버튼(`NasFileInfo.path`, 신규 파일 응답 `path`).
- 테스트: 백엔드 204건, 프론트 107건 통과.

### 2차 코드 리뷰 반영 (2026-11-29)

| 문제 | 조치 |
| --- | --- |
| 읽기 모드 세션 키가 폐기되지 않아 NAS에서 바뀐 파일도 예전 캐시를 봄 | 읽기 전용 세션 키를 파일 상태(수정 시각·크기)에 묶음. 편집 세션은 닫힐 때까지 유지 |
| local 외 프로필에서 PDF 미리보기가 로그인 요청 없이 403 | 스트리밍은 Bearer 토큰 요청만 인증 없이 통과, 그 외는 401 + `WWW-Authenticate` |
| 부서 이동 + 퇴사가 같은 회차에 오면 "권한 유지" 알림 뒤 회수 | 재직상태를 먼저 처리하고, 회수 대상에게는 부서 이동 알림을 보내지 않음 |
| 동시 실행 충돌 직후 상대 실행이 끝나면 404 | RUNNING이 없으면 가장 최근 실행을 돌려줌 |
| 투입 예정 참여 회수 시 이탈일 < 투입일 | 이탈일 = 투입일, 타임라인은 "투입 예정 취소" |
| 저장본 다운로드 실패 시 500 | `{"error": 1}`로 응답, 세션 유지 |

남은 과제: `BudgetAmountMasker`의 집행률 계산·백만원 변환을 예산 슬라이스에서 `*Calculator`·응답 DTO로 옮긴다 (backend/CLAUDE.md 규칙).
