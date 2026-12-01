# 슬라이스: 로드맵 1단계 "협업 기반"

- 근거: [`roadmap-collab.md`](roadmap-collab.md) 4.1, 결정 [`roadmap-collab-review.md`](roadmap-collab-review.md) D-1~D-9, [`../design.md`](../design.md) 4.12·4.15·4.18·8장
- 적용 스킬: `feature-slice`, `history-logging`, `db-migration`, `calc-rules`
- 상태: **구현 완료 (2026-12-02)** — 결과와 설계 대비 차이는 §L
- 진행 방식: 단계마다 `./mvnw test`·`npm test` 통과 → 커밋

---

## 0. 범위

| # | 기능 | 끝나면 |
| --- | --- | --- |
| A | 관리자 역할 분리 (SYS_ADMIN / PMO), `GOV_MANAGER` → PMO 통합 | 시스템 관리자는 사업을 보지 않고, PMO가 전체 사업을 조회·관리 |
| B | 기밀 열람 권한 (PMO 요청 → 사업 PM 승인, 최대 30일) | PMO가 필요할 때만 기밀 사업을 조회 |
| C | 감사 로그 기록 | PMO의 비참여 사업 접근·기밀 열람·권한 변경이 남음 |
| D | 참여자 관리 화면·API | PM·PMO가 사용자를 검색해 넣고, 역할·투입·이탈일 관리 |
| E | Task 담당자를 사용자로 지정 | "나에게 배정된 업무"를 판정할 수 있음 |
| F | 알림 화면 (헤더 배지·목록) | 알림을 화면에서 확인·읽음 처리 |
| G | 내 업무 (`/my`) | 여러 사업의 내 할 일과 위험 신호를 한 화면에 |

**이번 범위 밖**: 업무 카드 상태 흐름·칸반·댓글·멘션(2단계), 관리자 콘솔 화면(5단계, 이번에는 역할 지정 API만), 메일·메신저 발송.

---

## A. 관리자 역할 분리

### 판정 규칙 변경 (`AccessPolicy`)

| 판정 | 지금 | 변경 |
| --- | --- | --- |
| 전역 역할 | `ADMIN`, `FINANCE`, `GOV_MANAGER` | `SYS_ADMIN`, `PMO`, `FINANCE` |
| 시스템 관리자 | 일반 사업 조회 / 기밀 이름·상태 | **사업 없음** (목록 제외, 상세 403) |
| PMO, 일반·대외비 | — | `FULL_READ` + 관리 |
| PMO, 기밀 | — | `MASKED`. 유효한 열람 권한이 있으면 `FULL_READ` (관리 없음) |
| 소관 팀장 | 그대로 | 그대로 |
| `canManage` | 활성 PM | 활성 PM, 또는 PMO(기밀 제외) |
| `canConfirmDecision` (신규, 2단계에서 사용) | — | 활성 PM만 (PMO 제외) |
| 예산 금액 | PM·APPROVER·FINANCE·정부사업 GOV_MANAGER | PM·APPROVER·FINANCE·PMO (기밀은 열람 권한이 있을 때만) |

**접근 근거(basis)**: `AccessPolicy.decide(user, project) → Decision(scope, basis)`
- `basis`: `MEMBER` / `DEPT_HEAD` / `PMO` / `GRANT` / `NONE`
- 기존 `scope()`, `canRead()` 등은 `decide()`를 감싸서 유지한다. 호출부와 기존 테스트를 그대로 쓰기 위해서다.
- `ProjectAccessInfo`에 `grantActive`(그 사용자의 유효한 열람 권한 여부)를 추가한다.

**함께 바뀌는 곳**
- `EhrSyncService.escalation`: 마지막 수신자를 `ADMIN` → `PMO`로
- `EhrSyncAdminService.checkAdmin`: `SYS_ADMIN`으로
- 시드: `lseoy`의 `GOV_MANAGER` 해제(AI 사업 PM으로만), 가상 PMO·SYS_ADMIN 사용자 추가 (§H)

### 전역 역할 지정 API (SYS_ADMIN, 화면은 5단계)

- `GET /api/v1/admin/users?q=` 사용자 목록·검색 (역할 포함)
- `PUT /api/v1/admin/users/{userId}/roles` `{ "roles": ["PMO"], "reason": "..." }`, 사유 필수
- 바꾸면 감사 로그 `ROLE_CHANGED` (변경 전·후 역할)
- 자기 자신의 `SYS_ADMIN`은 해제할 수 없다 (관리자가 없어지는 상황 방지)

---

## B. 기밀 열람 권한

| 단계 | 누가 | API | 결과 |
| --- | --- | --- | --- |
| 요청 | PMO (기밀 사업 `MASKED` 상태) | `POST /api/v1/projects/{id}/access-grants` `{ reason, days }` (days ≤ 30) | `REQUESTED`, 사업 PM 전원에게 알림 `ACCESS_REQUESTED` |
| 승인·거절 | 그 사업의 활성 PM | `PATCH …/access-grants/{grantId}` `{ decision: APPROVE\|REJECT, comment }` | 승인: `expires_at = 승인일 + days`. 요청자에게 알림 `ACCESS_DECIDED` |
| 회수 | PM | `POST …/access-grants/{grantId}/revoke` `{ reason }` | 즉시 만료 |
| 조회 | PM (그 사업), 요청자 본인 | `GET …/access-grants` | 요청·승인 이력 |

- 열람 권한은 **조회만** 준다. 쓰기·관리·결정 확정은 없다.
- 만료는 판정할 때 `expires_at > now`로 계산한다. 만료 배치는 두지 않는다.
- 요청·승인·거절·회수는 모두 감사 로그에 남긴다.
- 화면
  - 대시보드 기밀 카드: PMO에게 **열람 요청** 버튼을 보여 주고, 사유·기간을 입력받는다.
  - 참여자 관리 화면: PM에게 **열람 요청** 목록과 승인·거절 버튼을 보여 준다.

---

## C. 감사 로그

```sql
audit_log (
  audit_id BIGSERIAL PK,
  occurred_at TIMESTAMPTZ NOT NULL,
  actor_user_id BIGINT REFERENCES app_user, actor_username VARCHAR(100) NOT NULL,
  action VARCHAR(30) NOT NULL CHECK (action IN ('READ','WRITE','MANAGE','DOWNLOAD',
         'ACCESS_REQUESTED','ACCESS_APPROVED','ACCESS_REJECTED','ACCESS_REVOKED','ROLE_CHANGED')),
  project_id BIGINT REFERENCES project,
  basis VARCHAR(20),                    -- PMO, GRANT, ...
  target VARCHAR(200),                  -- 요청 경로 또는 대상 설명
  detail JSONB,
  created_by / created_at / updated_by / updated_at
)  INDEX (project_id, occurred_at DESC), INDEX (actor_user_id, occurred_at DESC)
```

- 추가만 한다. 수정·삭제 API는 없다.
- 기록 주체: `ProjectAccessChecker`가 판정 근거가 `PMO`·`GRANT`일 때 `AuditRecorder`를 호출한다. 판정 함수(`AccessPolicy`)는 순수 함수로 유지한다.
- 기록은 **별도 트랜잭션**(REQUIRES_NEW)으로 한다. 조회 트랜잭션(readOnly) 안에서도 남고, 본 작업이 롤백돼도 접근 사실은 남는다.
- **조회(READ) 중복 억제**: 같은 사용자·사업·행위는 10분에 1건만 남긴다. 화면 하나가 API를 여러 번 불러 로그가 폭증하는 것을 막는다. 쓰기·관리·권한 관련 기록은 매번 남긴다.
- 목록 API(`scopeOf`)는 기록하지 않는다. 목록에는 PMO에게도 이름·상태만 보이기 때문이다.
- 조회 화면은 5단계에서 만든다.

---

## D. 참여자 관리

### API

| API | 권한 | 내용 | 이력 |
| --- | --- | --- | --- |
| `GET /api/v1/projects/{id}/members` | 조회 | 참여자 목록 (활성·종료 구분, 이름·부서·역할·투입·이탈일) | — |
| `POST …/members` `{ userId, role, joinedAt, reason? }` | 관리 | 추가. 재직 중인 사용자만, 같은 역할로 활성 중복 불가 | `MEMBER_CHANGED` "홍길동 참여 (MEMBER)", 추가된 사람에게 알림 `MEMBER_ADDED` |
| `PATCH …/members/{memberId}` `{ role?, leftAt?, reason }` | 관리 | 역할 변경·이탈일 지정, **사유 필수** | `MEMBER_CHANGED` "PM: A → B" 등 |
| `GET /api/v1/users?q=` | PM 또는 PMO | 재직 중인 사용자 검색 (이름·계정·부서, 최소 항목만) | — |

**규칙**
- 활성 PM이 1명뿐이면 그 PM을 내보내거나 역할을 바꿀 수 없다. 새 PM을 먼저 지정해야 한다.
- 이탈일은 투입일보다 앞설 수 없다.
- 참여자 행은 지우지 않는다. 이탈일로 끝낸다(설계서 5장 "누가 언제 담당했는지").
- 등록할 수 있는 사람은 `app_user`에 있는 사용자뿐이다. 외부 인력 계정은 6단계 SSO에서 정한다.

### 화면 `/projects/{id}/members`

- 사이드바의 사업 메뉴에 "참여자"를 추가한다.
- 활성 참여자 표, 종료된 참여 접기, 관리 권한이 있으면 **참여자 추가**(사용자 검색 → 역할·투입일) 및 행별 역할 변경·이탈 처리(사유 입력 창).
- PM에게는 기밀 열람 요청 목록과 승인·거절 버튼을 함께 보여 준다.

---

## E. Task 담당자를 사용자로 지정

- 마이그레이션: `task.assignee_user_id BIGINT REFERENCES app_user`(NULL 허용), 인덱스.
- 기존 `assignee` 문자열은 그대로 둔다. 사용자를 지정하면 표시 이름으로 채우고, 외부 인력·이전 데이터는 문자열만 쓴다.
- `PUT /tasks/{taskId}`에 `assigneeUserId`를 추가한다. 그 사업의 활성 참여자만 지정할 수 있다.
- **이력 규칙(D-5 중 담당 부분을 이번에 적용)**
  - 첫 배정(미지정 → A): 사유 없음, A에게 알림 `TASK_ASSIGNED`
  - 담당 변경(A → B): 사유 필수, `MEMBER_CHANGED`, B에게 알림
  - history-logging 스킬 표의 "담당자·참여자 변경" 행을 이 규칙으로 고친다.
- WBS 상세 창의 "정보 수정"에서 담당자를 참여자 목록에서 고르게 한다(직접 입력은 외부 인력용으로 유지).

---

## F. 알림 화면

- 헤더(사이드바 상단 또는 본문 우측 상단)에 **알림 배지**(읽지 않은 수). 60초마다 다시 불러온다.
- 누르면 목록이 열린다: 유형 아이콘, 내용, 시각, 해당 사업으로 이동. 하나 읽음, **모두 읽음**(`PATCH /api/v1/notifications/read-all` 신규).
- 알림 유형 추가 (V6에서 CHECK 확장): `MEMBER_ADDED`, `TASK_ASSIGNED`, `ACCESS_REQUESTED`, `ACCESS_DECIDED`. 기존 `MEMBER_DEPT_CHANGED`, `PM_REVOKED` 유지. (`MENTIONED`, `DUE_SOON`, `OBLIGATION_DUE`는 해당 단계에서 추가)

---

## G. 내 업무 (`/my`)

`GET /api/v1/me/work` 응답 (모두 서버에서 계산):

| 구역 | 내용 |
| --- | --- |
| 나에게 배정된 업무 | 내가 활성 참여 중인 사업에서 `assignee_user_id = 나`이고 완료가 아닌 세부 Task. 사업명·공정·마감일(계획 종료일)·지연 여부 |
| 7일 내 마감 | 위 업무 중 마감이 오늘~7일 이내 (지난 것은 "지연"으로 맨 위) |
| 내가 PM인 사업의 위험 신호 | 활성 PM인 사업 중 상태 신호가 주의·위험인 사업과 사유 |
| 나를 멘션한 글 | 2단계에서 추가 (이번에는 자리만 두지 않음) |

- 사이드바 맨 위에 "내 업무" 메뉴를 추가한다.
- 기밀 사업도 내가 참여자면 그대로 보인다(참여자는 전체 권한).

---

## H. 데이터 모델 (V6 마이그레이션)

```sql
-- 전역 역할 재정의: 데이터 이전 후 CHECK 교체
UPDATE app_user_role SET role = 'SYS_ADMIN' WHERE role = 'ADMIN';
UPDATE app_user_role SET role = 'PMO'       WHERE role = 'GOV_MANAGER';
ALTER TABLE app_user_role DROP CONSTRAINT <기존 CHECK>, ADD CHECK (role IN ('SYS_ADMIN','PMO','FINANCE'));

project_access_grant (grant_id, project_id, grantee_user_id, requested_reason, requested_days (1~30),
  status CHECK (REQUESTED, APPROVED, REJECTED, REVOKED), decided_by, decided_at, decision_comment,
  expires_at, revoked_reason, 감사 컬럼)  INDEX (project_id, grantee_user_id)

audit_log (§C)

task + assignee_user_id (FK, NULL 허용) + INDEX

notification.type CHECK 확장 (§F)
```

- 기존 CHECK 이름은 V1·V4가 자동 생성한 이름이므로, 마이그레이션에서 `pg_constraint`로 찾아 지운다.
- **시드 (가상)**
  - `lseoy`: `GOV_MANAGER` 해제 (AI 사업 PM 그대로)
  - PMO 가상 사용자 `yoonsj`(윤서준, 연구지원팀)
  - SYS_ADMIN 가상 사용자 `kangdy`(강도윤, IT운영팀)
  - 가상 열람 권한 이력 1건 (만료된 것)
  - ERP 세부 Task 몇 건에 `assignee_user_id` 지정 (내 업무 확인용)
  - `FakeEhrClient` local 데이터도 같이 맞춘다.

---

## I. 테스트 계획

| 구분 | 케이스 |
| --- | --- |
| `AccessPolicyTest` (갱신) | SYS_ADMIN은 일반·기밀 모두 NONE / PMO: 일반 FULL_READ + 관리 가능 + 쓰기 불가 / 기밀 MASKED, 유효 권한이면 FULL_READ·관리 불가 / 만료된 권한은 MASKED / 결정 확정은 PM만 / 예산 금액 PMO 가능, 기밀은 권한이 있을 때만 / basis 판정 |
| `ProjectAccessCheckerTest` | PMO 상세 조회 시 감사 1건, 10분 내 재조회는 0건, 쓰기는 매번 / 참여자 조회는 감사 없음 / GRANT 조회 감사 |
| `AccessGrantServiceTest` | 요청(PMO만, 기밀만, days 1~30) / PM만 승인·거절 / 승인 후 조회 가능·쓰기 불가 / 만료 후 불가 / 회수 즉시 불가 / 알림·감사 |
| `ProjectMemberServiceTest` | 추가·역할 변경·이탈 / 사유 필수 / 마지막 PM 보호 / 비재직자 추가 불가 / 이탈일 < 투입일 거부 / PMO 관리 가능, 팀장 불가 / 이벤트·알림 |
| `TaskServiceTest` (추가) | 첫 배정 사유 없음 + 알림 / 변경 사유 필수 / 비참여자 지정 거부 |
| `MyWorkServiceTest` | 배정 업무·7일 마감·지연 정렬, PM 사업 위험 신호, 다른 사람 업무 제외 |
| `AdminRoleServiceTest` | SYS_ADMIN만, 사유 필수, 감사, 자기 SYS_ADMIN 해제 불가 |
| `EhrSyncServiceTest` (갱신) | 유일 PM 회수 시 팀장 없으면 PMO에게 알림 |
| `LocalProfileSeedAccessTest` (갱신) | `yoonsj`(PMO): 일반 사업 전체 + 기밀 이름·상태 / `kangdy`(SYS_ADMIN): 목록 비어 있음 / `lseoy`: AI·ERP |
| 프론트 | 알림 배지·목록·모두 읽음, 내 업무 구역, 참여자 추가·역할 변경(사유 창), 기밀 카드 열람 요청(PMO만), PM 승인 목록 |

---

## J. 작업 순서

| 단계 | 내용 |
| --- | --- |
| 1 | `AccessPolicy` 테스트 먼저 → 규칙·basis 구현 |
| 2 | V6 마이그레이션, 엔티티, 시드·FakeEhrClient 데이터 |
| 3 | 감사 로그(`AuditRecorder`), 열람 권한 서비스·API, 역할 지정 API, e-HR 알림 수신자 변경 |
| 4 | 참여자 관리 API, 사용자 검색, Task 담당 사용자 지정, 내 업무 API, 알림 모두 읽음 |
| 5 | api.md → `gen:api` → 화면: 알림 배지, 내 업무, 참여자 관리, 기밀 카드 열람 요청 |
| 6 | 문서: features.md 6장(예정 → 현재), CLAUDE.md 구현 전 주석 제거, history-logging 스킬 담당자 행, CHANGELOG |

**예상 변경**: 백엔드 신규 약 20개·수정 약 15개, 프론트 신규 약 8개·수정 약 6개, 마이그레이션 1개, 문서 6개. **새 의존성 없음.**

---

## K. 결정 사항 (추천안 채택)

| ID | 질문 | 추천 |
| --- | --- | --- |
| S1-1 | 감사 로그 조회(READ) 중복 억제 | 같은 사용자·사업 10분에 1건 (쓰기·관리·권한은 매번) |
| S1-2 | 사용자 검색을 누가 쓸 수 있나 | 활성 PM이거나 PMO인 사람만 (사내 인원 명단 노출 최소화) |
| S1-3 | 참여자 **추가** 때도 사유가 필요한가 | 선택 (역할 변경·이탈은 필수) |
| S1-4 | 마지막 PM 보호 | 새 PM을 먼저 지정해야 기존 PM을 바꾸거나 내보낼 수 있음 |
| S1-5 | 시드의 `lseoy`(현재 GOV_MANAGER) | 역할 해제, PMO·SYS_ADMIN 가상 계정을 따로 추가 |
| S1-6 | 알림 갱신 주기 | 60초마다 다시 불러오기 (실시간 푸시는 범위 밖) |
| S1-7 | 담당 변경 규칙(D-5 담당 부분)을 1단계에서 적용 | 적용 (담당자 사용자 지정과 함께 들어가야 일관됨) |

---

## L. 구현 결과 (2026-12-02)

### 테스트

| 구분 | 결과 |
| --- | --- |
| 백엔드 `./mvnw test` | **261건 통과** (신규: AccessPolicy 12, AuditedAccess 7, AccessGrantService 8, ProjectMemberService 7, TaskAssignee 5, MyWorkService 3, AdminUserService 3, Notification 1, LocalProfileSeedAccess 4 / 갱신: ProjectAccessChecker, EhrSyncService) |
| 프론트 `npm test` / `lint` / `typecheck` | **125건 통과** (신규 18) / 통과 / 통과 |
| 마이그레이션 | 빈 DB에 V1~V6 + 시드 적용 확인 (`gen:api`용 임시 DB) |

### 설계 대비 차이

- **열람 권한 회수**: `DELETE` 대신 `POST …/access-grants/{grantId}/revoke`. 기록을 지우지 않는 상태 변경이라 의미에 맞추고, 본문(사유)을 확실히 받기 위해서다.
- **`audit_log`에 외래 키를 두지 않음**: 본 작업과 별도 트랜잭션으로 기록하므로 아직 커밋되지 않은 사용자·사업을 참조할 수 있고, 사용자·사업이 정리돼도 감사 기록은 남아야 한다. 대신 `actor_username`을 함께 저장한다.
- **열람 권한은 PMO 역할이 있을 때만 유효**: 역할이 해제되면 남은 권한 행으로는 조회할 수 없다.
- **PMO가 소관 팀장이기도 하면** 접근 근거는 `DEPT_HEAD`(평소 업무)로 보고 감사 대상에서 뺀다. 관리 권한은 PMO 역할로 판정한다.
- **내 업무 `dDay` 부호**: 프로젝트 공통 규칙(음수 = 남은 일수)에 맞췄다 (마일스톤 `dDay`, 화면 `displayDDay`와 같음).
- **생성 API 이름**: 새 API에 `operationId`를 지정해 `useListMembers`, `useRequestAccess`처럼 읽히는 이름으로 생성했다.
- **사이드바 사용자 표시**: 고정값("김민준")이던 것을 `GET /api/v1/me`로 바꿨다.
- **알림 배지 위치**: 사이드바 상단(로고 옆). 별도 상단 바가 없는 현재 레이아웃에 맞췄다.

### 운영 메모

- 개발 중 띄워 둔 로컬 백엔드가 devtools 재시작으로 V6·새 시드를 로컬 DB에 이미 적용했다. 적용된 V6는 최종 파일과 같다. **V6는 더 고치지 않는다** (고치면 Flyway 체크섬 오류 → 새 마이그레이션으로 처리).
- 남은 과제: 관리자 콘솔 화면(5단계), 감사 로그 조회 화면(5단계), 메일·메신저 알림(6단계).
