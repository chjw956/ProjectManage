# API 계약 (ProjTrack)

Base URL: `/api/v1`

---

## 프로젝트 (Project)

### 로그인 (Auth)

설계: `docs/plans/pilot-auth-deploy.md` §A (결정 PD-1~PD-5). Base `/api/auth`. **local 프로필은 쓰지 않는다**(`X-Dev-User`).

| API | 내용 |
|------|------|
| `GET /api/auth/config` | `{ mode }` — `dev`(local, 로그인 화면 없음) / `form`(아이디·비밀번호) / `none`(로그인 미설정) |
| `POST /api/auth/login` `{ username, password }` | **`204`** + 세션 쿠키. AD(LDAPS)로 비밀번호를 확인하고 동기화된 재직 사용자와 잇는다. `DOMAIN\계정`·`계정@도메인`도 받는다 |
| `POST /api/auth/logout` | **`204`**, 세션 폐기 |

| 응답 | 경우 |
|------|------|
| `401` `아이디 또는 비밀번호가 맞지 않습니다.` | 비밀번호 틀림, AD 계정 잠김·만료, **같은 계정 10분 5회 실패 뒤 15분** (모두 같은 문구) |
| `403` `사용 권한이 없는 계정입니다.` | AD는 맞지만 플랫폼에 없거나 재직 중이 아님 (감사 로그 `DENIED`) |
| `503` | AD에 연결할 수 없음, 로그인 미설정(`auth.mode=none`) |

- **세션**: 유휴 60분, 쿠키 `HttpOnly`·`SameSite=Lax`(운영 `Secure`). 로그인할 때 세션을 새로 만든다.
- **CSRF**: 세션 쿠키를 쓰므로 `POST·PUT·PATCH·DELETE`에 `X-XSRF-TOKEN` 헤더(= `XSRF-TOKEN` 쿠키 값)가 필요하다. 없으면 `403`. 쿠키는 아무 응답에서나 받는다(화면은 axios가 자동으로 붙인다). 예외: OnlyOffice 콜백, 연동 API(토큰·무상태).
- 로그인이 필요한 API에 세션이 없으면 `401`(본문만, 브라우저 로그인 창을 띄우는 `WWW-Authenticate` 없음).
- 감사 로그: `LOGIN`, `LOGIN_FAILED`(`detail.reason` = `BAD_CREDENTIALS`·`ACCOUNT_LOCKED`·`ACCOUNT_DISABLED`·`PASSWORD_EXPIRED`·`LOCKED`(플랫폼 잠금), 계정 이름·IP만), `LOGOUT`. 비밀번호는 어디에도 남기지 않는다.

### 공통: 인증·권한

- 모든 API는 로그인 사용자 기준으로 **사업 단위 권한**을 검사한다 (설계: `docs/plans/slice-auth-ehr.md` §2).
- 권한은 `project_member`의 활성 참여(투입일 ≤ 오늘 < 이탈일)가 기준이다. 재직상태가 `ACTIVE`가 아닌 사용자(휴직·퇴사)는 모든 사업에서 거부된다.
- 전역 역할 (설계: `docs/plans/slice-collab-base.md` §A)

  | 역할 | 사업 접근 |
  |------|------|
  | `PMO` | 일반·대외비 사업 조회 + 관리(참여자·PM). 업무 내용 쓰기 없음. 기밀 사업은 이름·상태만, 열람 권한이 있으면 조회만 |
  | `SYS_ADMIN` | 사업 없음 (사용자·역할·e-HR 동기화 API만) |
  | `FINANCE` | 조회 범위 안에서 예산 금액 열람 |

- PMO의 비참여 사업 조회·관리, 열람 권한 조회는 감사 로그에 남는다 (조회는 같은 사업 10분에 1건).
- 사업이 없으면 `404`, 사업은 있는데 권한이 없으면 `403` (ProblemDetail).
- local 프로필에서만 `X-Dev-User: {username}` 헤더로 사용자를 바꿀 수 있다. 다른 프로필에서는 무시된다.
- 모든 응답에 **`X-Request-Id`** 헤더가 붙는다. 요청에 `X-Request-Id`(영문·숫자·`-` 8~64자)를 보내면 그 값을 이어 쓴다. 서버 로그의 요청 ID와 같으므로 오류 문의 때 이 값을 알려 준다 (logging-review.md L-A).
- 권한 거부(`403`)는 감사 로그 `DENIED`로 남는다(같은 계정·사업 10분 1건, 보관 사업의 읽기 전용 거부는 제외). 경로 변수·파라미터 형식 오류는 `400`.

---

### GET /api/v1/projects
포트폴리오 대시보드용 사업 목록 조회. **사용자가 볼 수 있는 사업만** 반환한다.

| 사용자와 사업의 관계 | 목록 |
|------|------|
| 활성 참여자 | 전체 필드 |
| 소관 팀장(사업 주관 부서 = 본인 부서), 정부사업의 정부사업 관리자, 시스템 관리자 | 전체 필드. **기밀 사업이면 마스킹 행** |
| 그 외 | 나오지 않음 (기밀 사업 포함) |

대외비 사업은 지금 일반 사업과 같은 규칙이다 (추후 기준이 정해지면 분리).

**응답 `200 OK`**
```json
[
  {
    "projectId": 1,
    "name": "스마트 팩토리 구축 사업",
    "type": "INTERNAL",
    "phase": "실행",
    "startDate": "2026-03-01",
    "endDate": "2027-02-28",
    "progress": 45,
    "openIssueCount": 2,
    "statusSignal": {
      "status": "CAUTION",
      "reasons": ["마일스톤 1주 지연"]
    },
    "nextMilestone": {
      "name": "전문위원회(2차)",
      "plannedDate": "2026-11-30",
      "dDay": -9
    },
    "nextObligation": null,
    "evidenceMissing": null,
    "masked": false
  },
  {
    "projectId": 7,
    "name": "가상 소재 공정 고도화 과제",
    "type": null,
    "phase": null,
    "startDate": null,
    "endDate": null,
    "progress": null,
    "openIssueCount": null,
    "statusSignal": { "status": "CAUTION", "reasons": [] },
    "nextMilestone": null,
    "masked": true
  }
]
```

**필드**

| 필드 | 타입 | 설명 |
|------|------|------|
| `projectId` | number | 사업 ID |
| `name` | string | 사업명 |
| `type` | `INTERNAL` \| `GOV` \| null | 사업 유형 (사내/정부). 마스킹 행은 null |
| `phase` | string \| null | 현재 단계 |
| `startDate` | string (ISO date) \| null | 사업 시작일 |
| `endDate` | string (ISO date) \| null | 사업 종료일 |
| `progress` | number (0–100) \| null | 진척률 (%). 마스킹 행은 null |
| `openIssueCount` | number \| null | 열린 이슈 수. 마스킹 행은 null |
| `statusSignal.status` | `NORMAL` \| `CAUTION` \| `DANGER` | 상태 신호 (마스킹 행에도 있음) |
| `statusSignal.reasons` | string[] | 상태 판단 사유 목록. 마스킹 행은 빈 배열 |
| `nextMilestone` | object \| null | 다음 마일스톤 요약. 마스킹 행은 null |
| `nextObligation` | object \| null | 정부사업의 가장 가까운 **미완료** 의무 일정 `{ obligationId, title, type, deadline, dDay }` (기한 초과 포함, `dDay` 양수 = 초과). 사내 사업·마스킹 행·없으면 null |
| `evidenceMissing` | number \| null | 정부사업의 증빙 누락 건수 (상태 신호에는 넣지 않음). 사내 사업·마스킹 행은 null |
| `archived` | boolean | 보관(종료)된 사업 (`includeArchived=true`일 때만 나온다) |
| `masked` | boolean | `true`면 기밀 사업의 비참여자용 행. `projectId`·`name`·`statusSignal.status`만 의미가 있고, 사업 홈·하위 리소스는 403 |

- **`?includeArchived=true`**: 보관(종료)된 사업도 포함한다. 기본은 제외 (설계: `docs/plans/slice-admin.md` A-2).

---

### POST /api/v1/projects
신규 사업 등록. 재직 중인 사용자 누구나 등록할 수 있고, **등록자가 PM으로 자동 등록**되며 주관 부서는 등록자 부서가 된다. 증적자료 폴더 경로를 함께 보내면 해당 경로를 사업의 NAS 폴더로 같은 트랜잭션에서 등록한다.
폴더 등록이 실패하면 사업 등록도 롤백된다.

**요청 본문**
```json
{
  "name": "가상 데이터 플랫폼 구축",
  "type": "INTERNAL",
  "phase": "계획",
  "startDate": "2027-01-01",
  "endDate": "2027-12-31",
  "summary": "사내 데이터 통합 플랫폼 구축",
  "evidenceFolderLabel": "증적자료",
  "evidenceFolderPath": "/mnt/nas/가상데이터플랫폼/증적자료"
}
```

| 필드 | 타입 | 필수 | 설명 |
|------|------|------|------|
| `name` | string | ✓ | 사업명 |
| `type` | `INTERNAL` \| `GOV` | ✓ | 사업 유형 |
| `phase` | string \| null | | 현재 단계 |
| `startDate` | string (ISO date) \| null | | 시작일 |
| `endDate` | string (ISO date) \| null | | 종료일 |
| `summary` | string \| null | | 한 줄 요약 |
| `evidenceFolderPath` | string \| null | | 증적자료 폴더 NAS 경로. 허용 루트(`nas.allowed-roots`) 하위여야 한다 |
| `evidenceFolderLabel` | string \| null | `evidenceFolderPath`가 있으면 ✓ | 등록할 폴더 이름 |
| `templateId` | number \| null | | 사업 템플릿. 있으면 `startDate`(= 협약 시작일) 필수, `endDate`가 없으면 템플릿 기본 기간. 사용 중이고 사업 유형이 같아야 한다. 같은 트랜잭션에서 공정·Task·마일스톤·(정부사업) 협약 기간·의무 일정(+증빙)·비목(0원)을 만들고 타임라인 `TEMPLATE_APPLIED` |

**응답 `201 Created`**: `GET /api/v1/projects` 목록 항목과 같은 형식

**오류 응답**

| 코드 | 설명 |
|------|------|
| `400 Bad Request` | 필수값 누락, 경로는 있는데 폴더 이름이 없음, 경로가 허용 루트 밖 |
| `403 Forbidden` | 미등록 계정 또는 재직 중이 아닌 사용자 |

---

### GET /api/v1/projects/{id}
사업 홈 요약 조회. 대시보드보다 상세한 정보를 포함하며, 최근 타임라인 이벤트를 함께 반환한다.

**경로 파라미터**

| 파라미터 | 타입 | 설명 |
|----------|------|------|
| `id` | number | 사업 ID |

**응답 `200 OK`**
```json
{
  "projectId": 1,
  "name": "스마트 팩토리 구축 사업",
  "type": "INTERNAL",
  "phase": "실행",
  "securityLevel": "NORMAL",
  "ownerDeptCode": "D100",
  "ownerDeptName": "디지털혁신팀",
  "startDate": "2026-03-01",
  "endDate": "2027-02-28",
  "summary": "IoT 기반 스마트 팩토리 구축으로 생산 효율 30% 향상 목표",
  "progress": 45,
  "openIssueCount": 2,
  "statusSignal": {
    "status": "CAUTION",
    "reasons": ["마일스톤 1주 지연", "이슈 2건 미해결"]
  },
  "nextMilestone": {
    "name": "전문위원회(2차)",
    "plannedDate": "2026-11-30",
    "dDay": -9
  },
  "recentEvents": [
    {
      "eventId": 101,
      "eventDate": "2026-11-15",
      "type": "DECISION",
      "summary": "2차 PoC 범위를 설비예지보전으로 한정"
    },
    {
      "eventId": 100,
      "eventDate": "2026-11-08",
      "type": "WEEKLY",
      "summary": "주간 업데이트: 1단계 개발 완료, 2단계 착수"
    }
  ]
}
```

**추가 필드 (목록 대비)**

| 필드 | 타입 | 설명 |
|------|------|------|
| `securityLevel` | `NORMAL` \| `CONFIDENTIAL` \| `SECRET` | 보안등급 |
| `ownerDeptCode` / `ownerDeptName` | string \| null | 주관 부서 |
| `archive` | object \| null | 보관(종료)된 사업이면 `{ archivedAt, archivedByName, reason }` |
| `canManage` | boolean | 사업 정보 수정·보관 버튼 (활성 PM, PMO(기밀 제외)). 보관 사업은 false |
| `canUnarchive` | boolean | 보관 해제 버튼 (PMO, 보관 사업만) |
| `summary` | string | 한 줄 요약 |
| `recentEvents` | array | 최근 타임라인 이벤트 (최대 5건, 최신순). **중요도 1 이상만** (업무 카드 정방향 이동 같은 잦은 기록 제외) |
| `recentEvents[].eventId` | number | 이벤트 ID |
| `recentEvents[].eventDate` | string (ISO date) | 이벤트 발생일 |
| `recentEvents[].type` | string | 이벤트 유형 (`DECISION`, `DECISION_DISCARDED`, `WEEKLY`, `ISSUE_OPENED`, `ISSUE_RESOLVED`, `SCHEDULE_CHANGED`, `MEMBER_CHANGED`, `MEETING`, `APPROVAL_DONE`, `BRIEFING_PINNED` 등). 전체 목록은 타임라인 API |
| `recentEvents[].summary` | string | 이벤트 한 줄 요약 |

**오류 응답**

| 코드 | 설명 |
|------|------|
| `403 Forbidden` | 접근 권한 없음. 기밀 사업은 참여자만 조회 가능 (목록의 마스킹 행 사업도 403) |
| `404 Not Found` | 존재하지 않는 사업 ID |

### PUT /api/v1/projects/{id}
사업 정보 수정 (설계: `slice-admin.md` §B, 결정 A-6). **활성 PM 또는 PMO(기밀 제외)**, PMO는 감사 로그 `MANAGE`. 보낸 값만 바꾼다(null은 유지). **`204`**

`{ "name"?, "phase"?, "summary"?, "startDate"?, "endDate"?, "clearStartDate"?, "clearEndDate"?, "securityLevel"?, "ownerDeptCode"?, "reason"? }`

| 변경 | 사유 | 기록 |
|------|------|------|
| 이름·한 줄 요약 | 없음 | 없음 |
| 단계 | 선택 | `PHASE_CHANGED` (`단계: 계획 → 실행`) |
| 시작·종료일 | **필수** | `SCHEDULE_CHANGED` (`사업 기간: A~B → C~D`, ref `PROJECT`) |
| 보안등급 | **필수** | `PROJECT_UPDATED` + **감사 로그 `SECURITY_CHANGED`** (전·후·사유) |
| 주관 부서 | **필수** | `PROJECT_UPDATED` (`사업 정보 변경: 주관 부서 A → B`). 없는 부서 코드는 400 |

**`400`**: 사유 없음, 종료일 < 시작일, 알 수 없는 보안등급 · **`403`**: 관리 권한 없음, 보관된 사업

### POST /api/v1/projects/{id}/archive · /unarchive
`{ "reason" }` (필수) → **`204`**. 보관(종료)과 해제 (결정 A-2).

| | 누가 | 타임라인 |
|------|------|------|
| 보관 | 활성 PM, PMO(기밀 제외, 감사 로그) | `PROJECT_ARCHIVED` (중요도 2) |
| 해제 | **PMO만** (기밀 포함, 비참여면 감사 로그) | `PROJECT_UNARCHIVED` (중요도 2) |

- 보관된 사업은 **모두에게 읽기 전용**: 모든 쓰기·관리·결정 확정 API와 댓글 작성·수정·삭제가 `403`. 조회·내보내기는 된다.
- 대시보드 목록(기본), 내 업무, 의무 일정 캘린더, 주간 보고서, 주간 업데이트 미작성·의무 일정 마감 알림에서 빠진다.
- **`400`**: 사유 없음, 이미 보관됨 / 보관되지 않음

---

## 마일스톤 (Milestone)

### GET /api/v1/projects/{projectId}/milestones
사업의 마일스톤 목록 조회.

**응답 `200 OK`**
```json
[
  {
    "milestoneId": 1,
    "projectId": 1,
    "name": "전문위원회(1차)",
    "type": "REVIEW",
    "plannedDate": "2026-10-30",
    "actualDate": "2026-10-30",
    "status": "DONE",
    "dDay": 22
  },
  {
    "milestoneId": 2,
    "projectId": 1,
    "name": "전문위원회(2차)",
    "type": "REVIEW",
    "plannedDate": "2026-11-30",
    "actualDate": null,
    "status": "TODO",
    "dDay": -9
  }
]
```

**필드**

| 필드 | 타입 | 설명 |
|------|------|------|
| `milestoneId` | number | 마일스톤 ID |
| `projectId` | number | 사업 ID |
| `name` | string | 마일스톤 명칭 |
| `type` | string | 유형 (`REVIEW`, `SUBMIT`, `ESTABLISH` 등) |
| `plannedDate` | string (ISO date) | 계획일 |
| `actualDate` | string (ISO date) \| null | 실제 완료일 |
| `status` | `TODO` \| `IN_PROGRESS` \| `DONE` | 상태 |
| `dDay` | number | D-day (음수=남은 일수, 양수=초과일수, 0=당일) |


### POST /api/v1/projects/{projectId}/milestones
마일스톤 생성.

| 필드 | 타입 | 필수 | 설명 |
|------|------|------|------|
| `name` | string | ✓ | 명칭 |
| `type` | string | | 유형 (`REVIEW`, `REPORT`, `SUBMIT`, `DELIVERY`, `ESTABLISH`, `DECISION`) |
| `plannedDate` | string (ISO date) | ✓ | 계획일 |

**응답 `201 Created`**: 마일스톤 목록 항목과 같은 형식 · **`400`**: 명칭·계획일 누락

### PUT /api/v1/projects/{projectId}/milestones/{milestoneId}
마일스톤 수정. 보내지 않은(null) 필드는 바꾸지 않는다.

| 필드 | 타입 | 설명 |
|------|------|------|
| `name` | string (필수) | 명칭 |
| `type` | string | 유형 |
| `plannedDate` | string (ISO date) | 계획일. **값이 바뀌면 `reason` 필수**, 타임라인 `SCHEDULE_CHANGED` 기록 |
| `actualDate` | string (ISO date) | 실제일 |
| `status` | `TODO` \| `IN_PROGRESS` \| `DONE` | 상태 |
| `reason` | string | 변경 사유 |

**응답 `200 OK`** · **`400`**: 계획일 변경인데 사유 없음

### DELETE /api/v1/projects/{projectId}/milestones/{milestoneId}
마일스톤 삭제. 요청 본문 `{ "reason": "..." }` 필수. 타임라인 `MILESTONE_DELETED` 기록.

**응답 `204 No Content`** · **`400`**: 사유 없음

---

## WBS (공정·세부 Task)

공정은 `parentId`가 없는 Task, 세부 Task는 공정을 `parentId`로 가진다.

### POST /api/v1/projects/{projectId}/tasks/processes
### POST /api/v1/projects/{projectId}/tasks/{parentId}/subtasks
공정 / 세부 Task 생성. 생성은 사유가 필요 없고 타임라인에 기록하지 않는다.

| 필드 | 타입 | 필수 | 설명 |
|------|------|------|------|
| `name` | string | ✓ | 이름 |
| `dept` | string | | 담당 부서 |
| `assignee` | string | | 담당자 |
| `plannedStart` | string (ISO date) | | 계획 시작일 |
| `plannedEnd` | string (ISO date) | | 계획 종료일 (시작일 이후) |

**응답 `201 Created`** · **`400`**: 이름 누락, 종료일 &lt; 시작일 · **`404`**: 다른 사업의 공정 ID

### PUT /api/v1/projects/{projectId}/tasks/{taskId}
기본 정보(이름·부서·담당자) 수정. 계획 일정은 `PATCH .../schedule`(사유 필수)로 바꾼다.

| 필드 | 타입 | 설명 |
|------|------|------|
| `name` | string | 이름 (null·빈 값이면 유지) |
| `dept` | string | 담당 부서 (null이면 유지, 빈 문자열이면 비움) |
| `assigneeUserId` | number | 담당자 사용자 ID. **그 사업의 활성 참여자만**. 지정하면 `assignee`(표시 이름)도 함께 채운다 |
| `assignee` | string | 외부 인력 등 사용자 계정이 없는 담당자 (null이면 유지, 빈 문자열이면 미지정) |
| `priority` | `HIGH` \| `MID` \| `LOW` \| `""` | 업무 카드 우선순위 (null이면 유지, 빈 문자열이면 해제). 이력 없음 |
| `reason` | string | 담당 **변경·해제**면 필수. **첫 배정(미지정 → 담당자)은 사유 없음** (결정 D-5). 변경은 타임라인 `MEMBER_CHANGED` (`업무명 담당자: A → B`) |

- 사용자로 지정되면 그 사람에게 알림 `TASK_ASSIGNED` (본인 지정은 제외), 담당자는 자동으로 관찰자가 된다.
- Task 응답(`TaskResponse`, 간트 행)에 `assigneeUserId`, `priority`가 함께 나간다.

**응답 `200 OK`** · **`400`**: 담당 변경인데 사유 없음, 참여자가 아닌 사용자 지정

### PATCH /api/v1/projects/{projectId}/tasks/{taskId}/schedule
계획 일정 변경. `{ "plannedStart", "plannedEnd", "reason" }` — 사유 필수, 종료일은 시작일 이후. 타임라인 `SCHEDULE_CHANGED` 기록.

### PATCH /api/v1/projects/{projectId}/tasks/{taskId}/status
업무 카드 상태 변경. `{ "newStatus": "PENDING|IN_PROGRESS|REVIEW|DONE", "reason" }` (결정 D-5)

| 이동 | 사유 | 타임라인 |
|------|------|------|
| 정방향 (예정 → 진행중 → 검토 → 완료, 건너뛰기 포함) | 없음 | `STATUS_CHANGED`, 중요도 0 |
| 되돌림 (예: 완료 → 진행중) | **필수** | `STATUS_CHANGED`, 중요도 1 |

- 진행중 이상으로 갈 때 실제 시작일이 비어 있으면 오늘, 완료면 실제 종료일 오늘·진행률 100. 완료를 되돌리면 실제 종료일을 비운다.
- **지연은 저장 상태가 아니다** (`DELAYED`는 400). 계획 종료일이 지났는데 완료가 아니면 응답의 `delayed`가 true (검토 중도 지연이 될 수 있다).
- 같은 상태로 보내면 변경·이벤트 없음.

**`400`**: 알 수 없는 상태, 되돌림인데 사유 없음

### GET /api/v1/projects/{projectId}/board?includeAllDone=false
칸반 보드 카드. 카드 = **세부 Task + 하위 Task가 없는 공정** (WBS와 같은 데이터). 완료 카드는 최근 14일에 끝난 것만, `includeAllDone=true`면 전체.

```json
{
  "cards": [
    { "taskId": 8, "processId": 2, "processName": "개발", "name": "핵심 모듈 개발", "status": "REVIEW",
      "priority": "HIGH", "progress": 90, "assigneeUserId": 3, "assignee": "박태현",
      "plannedStart": "2026-09-01", "plannedEnd": "2026-11-30", "actualEnd": null,
      "dDay": 2, "delayed": true, "commentCount": 3, "attachmentCount": 1 }
  ],
  "doneHidden": 4
}
```

- `dDay`는 공통 규칙(음수 = 남은 일수, 양수 = 지난 일수), `delayed`는 서버 계산. `doneHidden` = 숨긴 오래된 완료 카드 수.

### DELETE /api/v1/projects/{projectId}/tasks/{taskId}
공정·세부 Task 삭제. 요청 본문 `{ "reason": "..." }` 필수. **공정을 삭제하면 하위 세부 Task도 함께 삭제**되고, 타임라인 `TASK_DELETED`는 최상위 1건만 기록한다.

**응답 `204 No Content`** · **`400`**: 사유 없음

---

## 공통 댓글·관찰자·첨부 (Collab)

대상(`targetType`): `TASK`, `ISSUE`, `DECISION`, `PAYMENT`(집행 항목). 첨부만 `EVIDENCE`(증빙 항목)도 받는다. 대상이 그 사업의 것이 아니면 `404`. 댓글은 타임라인에 남지 않는다.

### 댓글
| API | 권한 | 내용 |
|------|------|------|
| `GET /api/v1/projects/{projectId}/comments?targetType=&targetId=` | 조회 | 작성순. 답글은 `parentCommentId` |
| `POST …/comments` `{ targetType, targetId, parentCommentId?, body }` | **조회** (팀장 코멘트 포함, 결정 S2-3) | 본문의 `@계정`을 멘션으로 해석. 답글은 1단계까지 |
| `PATCH …/comments/{commentId}` `{ body }` | 작성자 | `edited: true` |
| `DELETE …/comments/{commentId}` | 작성자 | 흔적을 남김: 목록에 `deleted: true`, `body: null` |

```json
{
  "comment": { "commentId": 31, "targetType": "TASK", "targetId": 8, "parentCommentId": null,
    "author": { "userId": 1, "username": "kminj", "displayName": "김민준" },
    "body": "@parkth 검토 부탁해요", "deleted": false, "edited": false,
    "createdAt": "2026-12-02T10:00:00+09:00", "editedAt": null,
    "mentions": [ { "userId": 3, "username": "parkth", "displayName": "박태현" } ] },
  "unreachableMentions": ["jungha"]
}
```

- `unreachableMentions`: 없는 계정이거나 **그 사업을 볼 수 없어 알림을 보내지 않은** 멘션.
- 알림: 멘션된 사람 → `MENTIONED`. 그 외 관찰자 → `COMMENT_ADDED` (작성자, 멘션 알림을 받은 사람, 지금 사업을 볼 수 없는 사람 제외).

### 관찰자
- `GET /api/v1/projects/{projectId}/watchers?targetType=&targetId=` → `[{ userId, username, displayName }]`
- `PUT …/watchers/me` `{ targetType, targetId, watching }` → 본인 등록·해제 (`204`)
- 자동 등록: 업무 담당자, 댓글 작성자, 멘션된 사람.

### 첨부 (원본 링크만, 업로드 없음)
| API | 권한 | 내용 |
|------|------|------|
| `GET …/attachments?targetType=&targetId=` | 조회 | `[{ documentId, title, source, location, docType }]` |
| `POST …/attachments` `{ targetType, targetId, title, source: "NAS"\|"URL", location }` | 쓰기 | NAS: **그 사업에 등록된 폴더 아래 경로만** (허용 루트 밖은 400). URL: http·https만 |
| `DELETE …/attachments/{documentId}?targetType=&targetId=` | 쓰기 | 대상에서 떼어 냄. 다른 곳에 연결되지 않은 링크면 링크도 삭제 |

- 업무 카드를 지우면 그 카드의 댓글·멘션·관찰자·첨부 연결도 함께 정리된다.

---

## 이슈 (Issue)

이슈·리스크 레지스터 (설계: `docs/plans/slice-collab-work.md` §D). 조회는 조회 권한, 등록·수정·상태 변경은 **쓰기 권한(PM·참여자)**.

### GET /api/v1/projects/{projectId}/issues?status=open|closed|all
| `status` | 내용 | 정렬 |
|------|------|------|
| `open` (기본) | 해결 전(OPEN, IN_PROGRESS). `openIssueCount`와 같은 기준 | 등급(HIGH → MID → LOW) → 목표일 빠른 순(미정은 뒤) → 발생일 빠른 순 |
| `closed` | 해결됨(CLOSED) | 최근 해결 순 |
| `all` | 둘 다 (해결 전 먼저) | 위 순서대로 |

그 외 값은 `400`.

```json
[
  {
    "issueId": 1, "title": "보안 감사 요건 추가 — 개인정보 처리 방침 반영 필요",
    "grade": "HIGH", "status": "OPEN", "assignee": "김민준", "assigneeUserId": 1,
    "occurredAt": "2026-11-10", "targetDate": "2026-12-15", "response": "법무팀 협의 진행 중.",
    "overdue": false, "resolution": null, "resolvedAt": null
  }
]
```

| 필드 | 타입 | 설명 |
|------|------|------|
| `grade` | `HIGH` \| `MID` \| `LOW` | 등급 (상·중·하) |
| `status` | `OPEN` \| `IN_PROGRESS` \| `CLOSED` | 등록 / 대응 중 / 해결 |
| `assignee` | string \| null | 담당자 표시 이름 (외부 인력은 이름만) |
| `assigneeUserId` | number \| null | 담당자 사용자 ID |
| `overdue` | boolean | **해결 전이고** 목표일이 오늘보다 이전이면 `true` (서버 계산) |
| `resolution` / `resolvedAt` | string / date \| null | 해결 내용·해결일 |

### GET …/issues/{issueId}
이슈 1건 (위와 같은 형식). 다른 사업의 이슈 ID는 `404`.

### POST …/issues
`{ "title", "grade", "assigneeUserId"?, "assignee"?, "targetDate"?, "response"? }` → `201`

- 발생일은 오늘. 담당자는 **그 사업의 활성 참여자만**(외부 인력은 `assignee` 이름).
- 타임라인 `ISSUE_OPENED` (중요도 1, **상급이면 2**). 등록자·담당자는 관찰자가 되고, 담당자에게 알림 `ISSUE_ASSIGNED`.

### PUT …/issues/{issueId}
`{ "title", "grade", "targetDate", "clearTargetDate", "response", "assigneeUserId", "assignee", "reason" }` — 보내지 않은(null) 값은 유지.

| 변경 | 사유 | 타임라인 |
|------|------|------|
| 등급·목표일 | 선택 | `ISSUE_UPDATED` (`이슈 X: 등급 중 → 상, 목표일 … → 미정`) |
| 담당 첫 배정 (미지정 → 담당자) | 없음 | 기록 없음, 담당자 알림 |
| 담당 변경·해제 (`assignee: ""`) | **필수** | `MEMBER_CHANGED` |
| 제목·대응 방안 | 없음 | 기록 없음 |

### PATCH …/issues/{issueId}/status
`{ "status": "OPEN|IN_PROGRESS|CLOSED", "resolution"?, "reason"? }`

| 이동 | 필수 | 타임라인 |
|------|------|------|
| → `CLOSED` (해결) | **`resolution`** (해결 내용) | `ISSUE_RESOLVED` (사유 칸 = 해결 내용, 상급이면 중요도 2). 해결일 = 오늘 |
| `CLOSED` → 다시 열기 | **`reason`** | `ISSUE_REOPENED`. 해결일 비움 |
| `OPEN` ↔ `IN_PROGRESS` | 없음 | 기록 없음 |

**`400`**: 필수값 누락, 참여자가 아닌 담당자 · **`403`**: 쓰기 권한 없음 · **`404`**: 사업·이슈 없음

---

## 결정 로그 (Decision)

설계: `slice-collab-work.md` §E. 조회는 조회 권한, **등록·변경·폐기는 활성 PM만**(PMO 제외). 결정은 고치지 않는다.

| API | 내용 |
|------|------|
| `GET /api/v1/projects/{projectId}/decisions?validOnly=false` | 최신순(결정 일자 → ID). `validOnly=true`면 유효만 |
| `GET …/decisions/{decisionId}` | 1건 (이전·후속 결정 포함) |
| `POST …/decisions` | 등록. `201` |
| `POST …/decisions/{decisionId}/discard` `{ "reason" }` | 폐기 (사유 필수). 유효한 결정만 |

**등록 요청**

| 필드 | 필수 | 설명 |
|------|------|------|
| `content` | ✓ | 결정 내용 |
| `reason` | ✓ | 선택 이유 (원칙 "결정은 이유와 함께") |
| `decisionDate` | | 미지정이면 오늘 |
| `background`, `alternatives`, `impact` | | 배경, 검토한 대안, 영향 범위 |
| `deciderUserId` | | 결정자 (그 사업 활성 참여자). 미지정이면 등록한 PM |
| `replacesDecisionId` | | **변경**: 이 유효 결정을 `CHANGED`로 바꾸고 새 결정을 후속으로 잇는다 |

- 등록 → 타임라인 `DECISION` (중요도 2, 이벤트 날짜 = 결정 일자, 사유 = 선택 이유). `eventId`로 1:1 연결. 변경이면 요약이 `결정 변경: …`이고 변경 전·후 내용이 남는다.
- 폐기 → `DECISION_DISCARDED` (사유 필수).
- 근거 문서는 공통 첨부(`targetType=DECISION`), 의견은 공통 댓글.

```json
{
  "decisionId": 2, "decisionDate": "2026-11-20", "content": "가상 솔루션 B로 변경",
  "background": "…", "alternatives": "…", "reason": "응답 속도 기준 충족", "impact": null,
  "decider": "김민준", "deciderUserId": 1, "status": "VALID", "discardedReason": null,
  "predecessor": { "decisionId": 1, "decisionDate": "2026-02-28", "content": "가상 솔루션 A 채택", "status": "CHANGED" },
  "successor": null, "eventId": 31
}
```

`status`: `VALID`(유효), `CHANGED`(변경됨 — `successor`가 있음), `DISCARDED`(폐기).
**`400`**: 내용·이유 누락, 유효하지 않은 결정의 변경·폐기, 참여자가 아닌 결정자 · **`403`**: 활성 PM 아님

---

## 타임라인 (Timeline)

### GET /api/v1/projects/{projectId}/timeline
설계: `slice-collab-work.md` §F. 조회 권한. 최신순(날짜 → ID).

| 파라미터 | 설명 |
|------|------|
| `from`, `to` | 기간 (ISO date, 포함). `to < from`이면 `400` |
| `types` | 유형 여러 개, **키 반복** (`types=DECISION&types=ISSUE_OPENED`) |
| `q` | 요약·사유 검색 (대소문자 무시, `%`·`_`는 글자 그대로) |
| `major` | `true`면 중요도 2(주요 사건)만 |
| `page`, `size` | 0부터, 기본 50건, 최대 200건 |

```json
{
  "items": [
    { "eventId": 31, "eventDate": "2026-11-20", "type": "DECISION", "summary": "결정 변경: 가상 솔루션 B로 변경",
      "author": "김민준", "source": "MANUAL", "importance": 2, "reason": "응답 속도 기준 충족",
      "beforeState": "{\"decision\": \"가상 솔루션 A 채택\"}", "afterState": "{\"decision\": \"가상 솔루션 B로 변경\"}",
      "refType": "DECISION", "refEntityId": 2,
      "documents": [ { "documentId": 5, "title": "가상 성능 검토서", "source": "URL", "location": "https://…" } ] }
  ],
  "total": 42, "page": 0, "size": 50
}
```

- `importance`: 0 잦은 진행(카드 정방향 이동) / 1 일반 변경 / 2 주요 사건(착수·결정·주간 업데이트·상급 이슈)
- `beforeState`·`afterState`: 변경 전·후 JSON 문자열 (없으면 null)
- `documents`: 이벤트에 직접 연결된 문서 + 관련 결정·이슈·집행 항목에 첨부된 문서
- 예산 이벤트(`refType`: `PAYMENT`·`GRANT`·`BUDGET_LINE`)의 `beforeState`·`afterState`에서 금액(`plannedAmount`·`actualAmount`·`govAmount`·`companyAmount`·`budget`)은 예산 금액 권한이 없으면 빠진다

---

## 주간 업데이트 (Weekly)

설계: `slice-collab-work.md` §G. 주차는 ISO 주차(`2026-W49`, 월요일 시작).

### GET /api/v1/projects/{projectId}/weekly
조회 권한. `{ currentWeek, currentWeekStart, current, history }` — `current`는 이번 주 업데이트(없으면 null), `history`는 최근 12주(최신순, 이번 주 포함).

### PUT /api/v1/projects/{projectId}/weekly
쓰기 권한. `{ "week"?, "doneText", "todoText", "issuesText", "statusChange" }`

- **사업·주차당 1건.** 같은 주에 다시 내면 내용을 고친다. `week` 미지정이면 이번 주, **이번 주·지난주만** 받는다.
- 한 일·할 일 중 하나는 필수. `statusChange`는 최대 200자.
- 처음 제출 → 타임라인 `WEEKLY` (중요도 2, `주간 업데이트(2026-W49): 한 일 첫 줄`). 다시 내면 처음 이벤트는 그대로 두고 `주간 업데이트(2026-W49) 수정: …`을 **중요도 0**으로 덧붙인다(이벤트는 고치지 않는다, 사업 홈에는 안 보임).

```json
{ "updateId": 7, "week": "2026-W49", "weekStart": "2026-11-30", "doneText": "- …", "todoText": "- …",
  "issuesText": null, "statusChange": null, "authorName": "김민준",
  "submittedAt": "2026-12-04T15:10:00+09:00", "updatedAt": "2026-12-04T15:10:00+09:00" }
```

### GET /api/v1/weekly-report?week=
팀 주간 보고서 초안. 재직 사용자. **요청자가 조회할 수 있는 사업**(참여, 소관 팀장, PMO는 일반 사업)이면서 그 주에 진행 중인 사업만 모은다. AI 요약 없이 정리만 한다.

```json
{ "week": "2026-W49", "weekStart": "2026-11-30", "submittedCount": 3,
  "missingProjects": ["가상 조용한 사업"], "markdown": "# 주간 보고 2026-W49 (11/30 ~ 12/04)\n\n작성 3건 / 대상 4건\n…" }
```

- PMO가 비참여 사업의 업데이트를 읽으면 사업별로 감사 로그에 남는다.
- **미작성 알림**: 매주 금요일 15:00(`weekly.reminder.cron`), 그 주 업데이트가 없는 진행 중 사업의 활성 PM에게 `WEEKLY_REMINDER`. `weekly.reminder.enabled=false`면 끈다.

---

## 예산 집행 현황 (Budget)

설계: `docs/plans/slice-budget.md` (3a). 사내·정부 사업 모두. 금액 **요청은 원 단위**, 응답 금액은 `BudgetAmountMasker`를 거친다.

| 행위 | 권한 |
|------|------|
| 조회 | 사업 조회 권한. **금액은 PM·승인권자·재무·PMO만**(기밀은 열람 권한이 있을 때만), 그 외에는 금액 `null`·`amountMasked: true`, 집행률·건수만 |
| 기준 이벤트 저장, 집행 항목 등록·수정·삭제 | **활성 PM만** (결정 B-3. PMO·참여자 `403`) |
| 댓글·첨부 | 공통 규칙 (`targetType=PAYMENT`) |

### GET /api/v1/projects/{projectId}/budget?q=&payType=&executor=&timing=&status=
예산 집행 현황 한 화면. **필터는 목록·요약·월별에 모두 적용**된다.

| 파라미터 | 값 |
|------|------|
| `q` | 항목명 검색 (대소문자 무시) |
| `payType` | `ADVANCE` 선금 / `INTERIM` 중도금 / `FINAL` 잔금 / `OTHER` 기타 |
| `executor` | `OWN` 자사 / `PARTNER` 상대사 / `JOINT` 양사 공동 / `JV` 법인 / `NONE` 미지정 |
| `timing` | `BEFORE` 설립 전·선투자 / `AFTER` 설립 후 / `UNCLASSIFIED` 미분류 |
| `status` | `PLANNED` 예정 / `PAID` 집행 / `DELAYED` 지연 |

```json
{
  "baseEvent": { "baseEventId": 1, "name": "JV 설립", "plannedDate": "2027-01-15", "memo": "가상 법인 설립 가정" },
  "totalCount": 9,
  "items": [
    { "paymentId": 4, "name": "가상 데이터 라벨링 용역", "payType": "INTERIM", "executorType": "PARTNER",
      "plannedDate": "2026-10-31", "plannedAmount": 60000000, "plannedMillion": 60,
      "actualDate": null, "actualAmount": null, "actualMillion": null,
      "status": "DELAYED", "timing": "BEFORE", "checkFlag": false, "incomplete": false,
      "approvalDocNo": null, "approvalDocUrl": null, "source": "MANUAL", "memo": null, "amountMasked": false }
  ],
  "summary": { "plannedMillion": 463, "executedMillion": 142, "executionRate": 30.7, "delayed": 1, "amountMasked": false },
  "inputCheck": { "needsCheck": 1, "plannedAmountMissing": 1, "executorMissing": 1, "incompleteCount": 3 },
  "monthly": [
    { "month": "2026-04", "plannedMillion": 100, "executedMillion": 100, "cumPlannedMillion": 100,
      "cumExecutedMillion": 100, "remainingMillion": 0, "cumRate": 100.0, "baseEventMonth": false }
  ],
  "canEdit": true,
  "amountVisible": true
}
```

| 필드 | 설명 |
|------|------|
| `totalCount` | 필터 전 전체 건수 (화면 `n / 전체건`) |
| `items[].plannedAmount` / `actualAmount` | 원 단위 (수정 폼용). 금액 권한이 없으면 `null` |
| `items[].plannedMillion` / `actualMillion` | 백만원 반올림 (표시용). 금액 권한이 없으면 `null` |
| `items[].status` | 계산: 실집행일 있음 → `PAID`, 없고 오늘 > 계획일 → `DELAYED`, 그 외 `PLANNED` |
| `items[].timing` | 계산: 비교일(실집행일, 없으면 계획일) < 기준일 → `BEFORE`, ≥ → `AFTER`, 기준일 미정 → `UNCLASSIFIED` |
| `items[].incomplete` | 계획금액 미정·집행 주체 미지정·입력 확인 중 하나 → **합계·월별에서 제외** |
| `summary.executionRate` | 집행 총액 ÷ 계획 총액 % (소수 1자리, 계획 총액 0이면 `null`). 금액 권한과 무관하게 나간다 |
| `summary.delayed` | 지연 건수 (입력 완전성과 무관) |
| `inputCheck` | 입력 점검 배너. 종류별 건수(한 항목이 여러 종류에 잡힐 수 있음), `incompleteCount` = 합계에서 뺀 항목 수 |
| `monthly[]` | 첫 달부터 마지막 달까지 빈 달 없이. 계획은 계획일의 월, 집행은 실집행일의 월. 값이 없는 달은 `null`. `remainingMillion` = 누계 계획 − 누계 집행(음수 허용), `cumRate` = 누계 집행 ÷ 누계 계획, `baseEventMonth` = 기준일이 있는 달 |
| `canEdit` | 활성 PM이라 쓸 수 있는지 (화면 버튼 표시용) |
| `amountVisible` | 금액 조회 권한 |

### PUT …/budget/base-event
`{ "name", "plannedDate"?, "memo"?, "reason"? }` — 사업당 1개(없으면 만든다). **예정일이 바뀌면(미정 ↔ 날짜 포함) `reason` 필수**, 타임라인 `BASE_EVENT_CHANGED` (`JV 설립: 2027-03-01 → 미정`). 이름·메모만 바꾸면 기록 없음. **`200`** `{ baseEventId, name, plannedDate, memo }`

### 집행 항목
| API | 내용 |
|------|------|
| `GET …/payments/{paymentId}` | 1건 (위 `items[]`와 같은 형식) |
| `POST …/payments` | 등록 → `201`. 처음부터 실집행이 있으면 `PAYMENT_EXECUTED` |
| `PUT …/payments/{paymentId}` | 수정. **보낸 값으로 모두 바꾼다** (비운 값은 비움) |
| `DELETE …/payments/{paymentId}` `{ "reason" }` | 삭제 (사유 필수) → `204`, `PAYMENT_DELETED`. 댓글·첨부 연결도 정리 |

요청 본문 (등록·수정)

| 필드 | 필수 | 설명 |
|------|------|------|
| `name` | ✓ | 항목명 |
| `payType` | ✓ | `ADVANCE`·`INTERIM`·`FINAL`·`OTHER` |
| `executorType` | | `OWN`·`PARTNER`·`JOINT`·`JV`, 없으면 미지정 |
| `plannedDate` | ✓ | 계획일 |
| `plannedAmount` | | 계획금액(원). 없으면 "계획금액 미정" |
| `actualDate`, `actualAmount` | | 실집행일·집행금액(원). **둘 다 있거나 둘 다 없어야** 한다 |
| `checkFlag` | | 입력 확인 필요 |
| `approvalDocNo`, `approvalDocUrl` | | 그룹웨어 결재 문서 번호·링크 (http·https만) |
| `memo` | | 비고 |
| `budgetLineId` | | 비목 (정부사업만, **그 사업 협약의 비목만**. 아니면 400). 연결·변경은 이력 없음. 응답 `items[]`에도 있다 |
| `reason` | 조건부 | 아래 표 |

| 변경 | 사유 | 타임라인 |
|------|------|------|
| 등록 (계획만) | 없음 | 기록 없음 |
| 실집행 입력 (미집행 → 집행) | 없음 | `PAYMENT_EXECUTED` (`항목 선금 집행 (2026-12-10)`) |
| 계획일·계획금액 변경 | **필수** | `PAYMENT_CHANGED` (`항목: 계획일 A → B, 계획금액 변경`) |
| 실집행 수정·취소 | **필수** | `PAYMENT_CHANGED` (`실집행 취소` 등) |
| 이름·구분·주체·결재 문서·메모·입력 확인 | 없음 | 기록 없음 |

- **타임라인 요약에는 금액을 넣지 않는다** (결정 B-7). 금액은 전·후 상태(`plannedAmount`·`actualAmount`)에만 있고, 타임라인 API가 금액 권한이 없는 사용자에게는 지운다.

**`400`**: 필수값 누락, 실집행 짝 불일치, 링크 형식, 사유가 필요한 변경인데 사유 없음 · **`403`**: 활성 PM 아님 · **`404`**: 사업·항목 없음, 다른 사업의 항목

---

## 정부사업 협약·비목 (Grant)

설계: `docs/plans/slice-budget.md` (3b). **정부사업(`GOV`)만**, 그 외 사업은 `404`. 금액은 예산 금액 규칙대로 마스킹한다.

| 행위 | 권한 |
|------|------|
| 조회 | 사업 조회 권한 (금액은 PM·승인권자·재무·PMO만, 그 외 `null`) |
| 협약 저장 | **사업 관리 권한**(활성 PM, PMO(기밀 제외)) — 사업 정보 관리 (D-2). PMO는 감사 로그 |
| 비목 등록·수정·삭제 | **활성 PM만** |

### GET /api/v1/projects/{projectId}/grant

```json
{
  "grant": { "grantId": 1, "taskNo": "FAKE-2026-R&D-00001", "agency": "가상전담기관",
    "agreementStart": "2026-03-01", "agreementEnd": "2027-02-28",
    "govAmount": 300000000, "govMillion": 300, "companyAmount": 100000000, "companyMillion": 100, "totalMillion": 400 },
  "lines": [
    { "lineId": 4, "name": "연구장비비", "budget": 50000000, "budgetMillion": 50, "executedMillion": 100,
      "remainingMillion": -50, "executionRate": 200.0, "paidCount": 1 }
  ],
  "budgetMillion": 400, "executedMillion": 142, "remainingMillion": 258, "executionRate": 35.5,
  "unlinkedCount": 0, "excludedCount": 1, "mismatch": false,
  "canEditGrant": true, "canEditLines": true, "amountVisible": true
}
```

| 필드 | 설명 |
|------|------|
| `grant` | 협약 정보. 아직 없으면 `null` |
| `lines[].executedMillion` | 계산: 그 비목에 연결된 **집행된** 항목의 집행금액 합. 입력이 불완전한 항목은 예산 화면 합계와 같이 뺀다 |
| `lines[].remainingMillion` | 예산 − 집행액 (초과 집행이면 음수) |
| `lines[].executionRate` | 집행액 ÷ 예산 % (예산 0이면 `null`). 금액 권한과 무관 |
| `lines[].paidCount` | 집행액에 들어간 건수 |
| `lines[].evidenceMissing` | 그 비목에 연결된 집행 항목의 증빙 누락 수 (계산) |
| `unlinkedCount` | 비목에 연결되지 않은 집행 건수 |
| `excludedCount` | 비목에 연결됐지만 입력이 불완전해 집행액에서 뺀 건수 |
| `mismatch` | 비목 예산 합계 ≠ 정부출연금 + 기업부담금. 협약 금액이 모두 미정이면 `false`, 금액 권한이 없으면 `null` |
| `canEditGrant` / `canEditLines` | 화면 버튼 표시용 |

### PUT …/grant
`{ "taskNo"?, "agency"?, "agreementStart"?, "agreementEnd"?, "govAmount"?, "companyAmount"?, "reason"? }` (금액은 원) — 사업당 1개, 없으면 만든다(첫 등록은 기록 없음).
**기존 협약의 기간·금액이 바뀌면 `reason` 필수**(승인일은 사유에 적는다), 타임라인 `GRANT_CHANGED` (`협약 변경: 기간 2026-03-01~2027-02-28 → 2026-03-01~2027-08-28, 정부출연금 변경`). 과제번호·전담기관만 바꾸면 기록 없음. **`400`**: 종료일 < 시작일, 사유 없음

### 비목
| API | 내용 |
|------|------|
| `POST …/grant/lines` `{ "name", "budget" }` | 등록 → `201` (기록 없음). 협약이 없으면 `400` |
| `PUT …/grant/lines/{lineId}` `{ "name", "budget", "reason"? }` | 수정. **예산이 바뀌면 `reason` 필수**, `BUDGET_CHANGED` (`비목 인건비: 예산 변경`) |
| `DELETE …/grant/lines/{lineId}` `{ "reason" }` | 삭제 (사유 필수) → `204`, `BUDGET_CHANGED` (`비목 X 삭제 (연결된 집행 n건은 미연결)`). 연결된 집행 항목은 지우지 않고 미연결로 |

- 타임라인 요약에는 금액을 넣지 않는다(B-7). 전·후 상태의 `govAmount`·`companyAmount`·`budget`은 금액 권한이 없으면 타임라인 API가 지운다.

**`403`**: 권한 없음 · **`404`**: 정부사업 아님, 다른 사업의 비목

---

## 정부사업 의무 일정 (Obligation)

설계: `docs/plans/slice-evidence.md` (4a). **정부사업만**, 그 외는 `404`. 조회는 조회 권한, 쓰기(등록·수정·완료·취소·삭제)는 **활성 PM만**.

### GET /api/v1/projects/{projectId}/obligations
`{ "items": [...], "canEdit": true, "hasGrant": true }` — 기한순. 협약이 없으면 `hasGrant: false`, 빈 목록.

```json
{ "obligationId": 3, "projectId": 2, "projectName": "AI 기반 공정 최적화 기술 개발", "type": "REPORT",
  "title": "1차년도 중간보고", "deadline": "2026-12-23", "doneDate": null, "submissionUrl": null, "memo": null,
  "status": "PENDING", "dDay": -10 }
```

| 필드 | 설명 |
|------|------|
| `type` | `REPORT` 보고 / `SETTLEMENT` 정산 / `OUTCOME` 성과 보고 / `OTHER` 기타 |
| `status` | 계산: 완료일 있음 → `DONE`, 없고 오늘 > 기한 → `OVERDUE`, 그 외 `PENDING` (기한 당일은 `PENDING`) |
| `dDay` | 공통 규칙 (음수 = 남은 일수, 양수 = 지난 일수) |

### GET /api/v1/obligations?from=&to=
전체 캘린더. 재직 사용자. **요청자가 조회할 수 있는 정부사업**의 의무 일정 중 기한이 `[from, to]`인 것(기밀은 참여자·열람 권한이 있을 때만). 기간 400일 이내, `to < from`이면 `400`. PMO가 비참여 사업 일정을 보면 감사 로그.

### 쓰기

| API | 사유 | 타임라인 |
|------|------|------|
| `POST …/obligations` `{ type, title, deadline, memo? }` → `201` | 없음 | 기록 없음. 협약이 없으면 `400` |
| `PUT …/obligations/{id}` `{ type, title, deadline, memo?, reason? }` | **기한이 바뀌면 필수** | `OBLIGATION_CHANGED` (`1차년도 중간보고: 기한 A → B`). 그 일정의 알림 기록을 지워 새 기한으로 다시 보낸다 |
| `POST …/obligations/{id}/complete` `{ doneDate?, submissionUrl? }` | 없음 | `OBLIGATION_DONE` (중요도 2, `… 제출 완료`). 완료일 미지정이면 오늘, 미래 날짜 `400`, 링크는 http·https |
| `POST …/obligations/{id}/reopen` `{ reason }` | **필수** | `OBLIGATION_CHANGED` (`…: 완료 취소`). 완료일·제출본 링크를 비운다 |
| `DELETE …/obligations/{id}` `{ reason }` → `204` | **필수** | `OBLIGATION_DELETED` |

- **상태 신호**: 기한 초과 1건 이상 → 위험 `정부사업 의무 기한 초과 n건`.
- **마감 알림**: 매일 08:00(`obligation.reminder.cron`), 미완료 일정의 D-30·D-14·D-7에 그 사업 **활성 PM**에게 `OBLIGATION_DUE`. 일정·단계마다 한 번만, 서버가 꺼져 놓친 날은 가장 가까운 단계 하나만. `obligation.reminder.enabled=false`면 끈다.

---

## 증빙 체크리스트 (Evidence)

설계: `docs/plans/slice-evidence.md` (4b). **정부사업만**, 그 외는 `404`. 대상은 집행 항목(`PAYMENT`)·의무 일정(`OBLIGATION`).

### GET /api/v1/projects/{projectId}/evidence?targetType=&targetId=
조회 권한. 대상을 주면 그 대상의 체크리스트, 비우면 사업 전체(증빙 탭). 대상 일자 → 대상 → 유형 순.

```json
{
  "items": [
    { "evidenceItemId": 3, "targetType": "PAYMENT", "targetId": 2, "targetName": "가상 AI 서버 도입 선금",
      "targetDate": "2026-04-28", "budgetLineId": 4, "budgetLineName": "연구장비비",
      "evidenceTypeId": 3, "typeName": "검수조서", "status": "MISSING", "missing": true, "naReason": null,
      "confirmedByName": null, "confirmedAt": null, "fileCount": 0 }
  ],
  "summary": { "total": 10, "missing": 3, "submitted": 2, "confirmed": 2, "notApplicable": 1, "obligationMissing": 1 },
  "byLine": [ { "lineId": 4, "lineName": "연구장비비", "missing": 1 }, { "lineId": null, "lineName": "미연결", "missing": 1 } ],
  "canEdit": true, "canWrite": true, "canConfirm": true, "canExport": true
}
```

| 필드 | 설명 |
|------|------|
| `status` | `MISSING` 미제출 / `SUBMITTED` 제출 / `CONFIRMED` 확인완료 / `NOT_APPLICABLE` 해당없음 |
| `missing` | 계산: 미제출이고 (집행 항목은 **실집행 있음**, 의무 일정은 **완료 처리됨 또는 기한 초과**). 계획만 있는 집행은 누락이 아니다 |
| `targetDate` | 집행 항목은 실집행일(없으면 계획일), 의무 일정은 기한 |
| `byLine` | 집행 항목의 비목별 누락 수 (누락 있는 비목만, 미연결은 `lineId: null`) |
| `canEdit` / `canWrite` / `canConfirm` / `canExport` | 활성 PM / 쓰기(PM·참여자) / PM·PMO(기밀 제외) / 예산 금액 권한 |

### 체크리스트 구성 (활성 PM)

| API | 내용 |
|------|------|
| 자동 | 정부사업에서 집행 항목·의무 일정을 **등록하면** 그 대상이 기본 대상인 유형을 미제출로 넣는다 (결정 V-3) |
| `POST …/evidence` `{ targetType, targetId, evidenceTypeId }` → `201` | 유형 추가. 이미 있으면·사용 안 하는 유형이면 `400` |
| `POST …/evidence/defaults` `{ targetType?, targetId? }` → `{ added }` | 기본 증빙 넣기 (기존 대상용). 비우면 사업 전체, 이미 있는 유형은 건너뜀 |
| `DELETE …/evidence/{itemId}` → `204` | 빼기. 확인완료는 `400`(먼저 확인 취소). 파일 연결도 정리 |

- 집행 항목·의무 일정을 지우면 그 증빙 항목과 파일 연결도 지운다.
- 파일은 공통 첨부 `targetType=EVIDENCE`. **파일을 붙이면 미제출 → 제출, 모두 떼면 제출 → 미제출**(기록 없음). 확인완료 증빙의 마지막 파일은 뗄 수 없다(`400`).

### PATCH …/evidence/{itemId}/status `{ status, reason? }`

| 이동 | 누가 | 조건 | 타임라인 |
|------|------|------|------|
| 미제출 → 제출 | 쓰기(PM·참여자) | 파일 1개 이상 | 없음 |
| 제출 → 미제출 | 쓰기 | | 없음 |
| 제출 → 확인완료 | **PM·PMO**(기밀 제외, PMO는 감사 로그) | | `EVIDENCE_CONFIRMED` (`가상 AI 서버 도입 선금: 세금계산서 확인`) |
| 확인완료 → 제출 | PM·PMO | **사유 필수** | `EVIDENCE_CHANGED` (`…: 세금계산서 확인 취소`) |
| 미제출·제출 → 해당없음 | 활성 PM | **사유 필수** | `EVIDENCE_CHANGED` (`…: 세금계산서 해당없음`) |
| 해당없음 → 미제출 | 활성 PM | | 없음 |

그 외 이동(예: 미제출 → 확인완료)은 `400`.

### GET …/evidence/export
정산용 증빙 리스트 **CSV (UTF-8 BOM)**. **예산 금액 권한**이 있어야 한다(그 외 `403`). 내려받을 때마다 감사 로그 `EXPORT`.
열: 대상, 비목, 항목명, 구분, 실집행일·기한, 집행금액(원), 증빙 유형, 상태, 누락, 해당없음 사유, 확인자, 확인일, 파일 위치. `=`·`+`·`-`·`@`로 시작하는 값은 앞에 `'`를 붙인다(엑셀 수식 방지).

### 증빙 유형 코드표

| API | 권한 | 내용 |
|------|------|------|
| `GET /api/v1/evidence-types?includeInactive=false` | 재직 사용자 | `[{ evidenceTypeId, code, name, defaultTarget, sortOrder, active, aliases }]` |
| `POST /api/v1/evidence-types` `{ code, name, defaultTarget?, sortOrder?, active?, aliases? }` → `201` | **PMO** | 코드는 영문 대문자·숫자·`_`, 중복 `400` |
| `PUT /api/v1/evidence-types/{typeId}` (같은 본문, 코드는 바뀌지 않음) | **PMO** | 지우지 않고 `active: false`로 끈다 |

- `defaultTarget`: `PAYMENT`·`OBLIGATION`이면 그 대상을 등록할 때 자동으로 들어간다. 없으면 수동으로만.
- 등록·수정은 감사 로그 `EVIDENCE_TYPE_CHANGED` (전·후 값).
- 기본 코드(V13): 세금계산서·거래명세서·검수조서(집행), 결과보고서·회의록(의무 일정), 견적서·계약서(수동). V26: 증적 결재 문서 `WA_EVIDENCE_DOC`(기본 대상 없음, 정부사업 WA 집행 항목에만 자동).
- `aliases`: 증적 챗봇이 질문에서 이 유형을 알아보는 다른 이름 (예: 세금계산서 = `세계, 계산서, 전자세금계산서`). 요청은 쉼표 구분 문자열(합쳐 500자), 응답은 배열. 앞뒤 공백·중복은 빼고, 보내지 않으면 유지, 빈 문자열이면 비운다. 바꾸면 다음 질문부터 바로 쓴다.

---

## 현재 사용자 (Me)

### GET /api/v1/me
로그인 사용자 정보. 등록된 사용자면 재직상태와 관계없이 반환한다 (퇴사·휴직 안내용).

```json
{
  "userId": 4,
  "username": "choisj",
  "displayName": "최수진",
  "deptName": "디지털혁신팀",
  "deptHead": true,
  "employmentStatus": "ACTIVE",
  "roles": [],
  "email": "choisj@example.internal",
  "affiliations": [ { "company": "HQ", "deptName": "디지털혁신팀", "rankName": "책임" } ]
}
```

| 필드 | 타입 | 설명 |
|------|------|------|
| `employmentStatus` | `ACTIVE` \| `LEAVE` \| `RETIRED` | e-HR 동기화 값 |
| `roles` | string[] | 전역 역할 (`SYS_ADMIN`, `PMO`, `FINANCE`) |
| `deptName` | string | 대표 소속 부서 (재직 → 본사 우선) |
| `deptHead` | boolean | 재직 중인 소속 중 하나라도 팀장이면 `true` |
| `affiliations` | array | 재직 중인 소속 (모두 재직이 아니면 전체), 본사 먼저. `company`: `HQ` 본사 / `SUB` 자회사. 본사·자회사 겸직이면 2개 (결정 E-14). 소속 정보가 없는 계정은 빈 배열 → `deptName`을 쓴다. 참여자 목록·사용자 검색·관리자 사용자 목록에도 같은 형식으로 있다 |

**`403`**: app_user에 없는 계정

---

## 알림 (Notification)

앱 내 알림. 본인 알림만 조회·처리한다. 화면은 헤더 알림 배지(60초마다 갱신).

### GET /api/v1/notifications?unread=true
| 파라미터 | 타입 | 설명 |
|------|------|------|
| `unread` | boolean | `true`면 읽지 않은 알림만 (기본 `false`) |

```json
[
  {
    "notificationId": 12,
    "projectId": 1,
    "type": "MEMBER_DEPT_CHANGED",
    "message": "박태현(E0003) 부서 변경: 개발팀 → 품질팀. 참여 권한은 유지됩니다. 계속 참여할지 확인해 주세요.",
    "createdAt": "2026-11-26T02:00:05+09:00",
    "readAt": null
  }
]
```

| `type` | 설명 |
|------|------|
| `MEMBER_DEPT_CHANGED` | 참여자 부서 이동 (받는 사람: 사업 PM, PM 본인이 이동했으면 주관 부서 팀장 → PMO) |
| `PM_REVOKED` | 유일한 PM이 퇴사·휴직으로 회수됨 (받는 사람: 주관 부서 팀장 → PMO) |
| `MEMBER_ADDED` | 사업 참여자로 추가됨 |
| `TASK_ASSIGNED` | 업무 담당자로 지정됨 |
| `ACCESS_REQUESTED` | 기밀 사업 열람 요청 (받는 사람: 그 사업 PM) |
| `ACCESS_DECIDED` | 열람 요청 승인·거절, 권한 회수 (받는 사람: 요청한 PMO) |
| `MENTIONED` | 댓글에서 언급됨 |
| `COMMENT_ADDED` | 관찰 중인 업무·이슈·결정에 새 댓글 |
| `ISSUE_ASSIGNED` | 이슈 담당자로 지정됨 |
| `WEEKLY_REMINDER` | 금요일 15:00, 이번 주 주간 업데이트 미작성 (받는 사람: 사업 활성 PM) |
| `OBLIGATION_DUE` | 정부사업 의무 일정 D-30·D-14·D-7 (받는 사람: 사업 활성 PM) |
| `WA_TXN_CHANGED` | 집행 항목이 생긴 법인카드 거래의 WA 결재가 취소·반려됨 (받는 사람: 사업 활성 PM, 금액 없음) |

### PATCH /api/v1/notifications/{notificationId}/read
읽음 처리. **응답 `204`** · **`404`**: 없는 알림 또는 다른 사람의 알림

### PATCH /api/v1/notifications/read-all
읽지 않은 내 알림을 모두 읽음 처리. **응답 `204`**

### 메일·메신저 수신 설정 (6b)
설계: `docs/plans/slice-notify.md` (결정 N-1~N-7). 앱 내 알림은 항상 만든다. 바깥 채널은 켜진 것(`notify.channels.*.mode` ≠ `off`)만 쓰고, `log` 모드는 실제로 보내지 않고 로그만 남기고, 메일 `smtp` 모드는 사내 SMTP로 보낸다.

| API | 권한 | 내용 |
|------|------|------|
| `GET /api/v1/me/notification-settings` | 재직 사용자 | `{ channels: [{ channel, available }], items: [{ type, label, inApp, mail, messenger, mailLocked, messengerLocked }] }` — `mail`·`messenger`는 지금 적용되는 값(기본값 + 내 설정) |
| `PUT /api/v1/me/notification-settings` | 재직 사용자 | `{ items: [{ type, channel: "MAIL"\|"MESSENGER", enabled }] }` → 위 형식. 잠긴 칸(`OBLIGATION_DUE`·`PM_REVOKED` 메일)을 끄거나 모르는 유형·채널이면 `400` |

- 보내는 내용: 제목 `[ProjTrack] 유형 이름 · 사업명`, 본문 = 알림 메시지 + 사업 홈 링크 + 수신 설정 링크. **기밀 사업은 `[ProjTrack] 기밀 사업 알림이 있습니다` + 링크만.** 메일 주소 = e-HR 메일, 메신저 ID = 로그인 계정.
- 재직 중이 아니거나 메일 주소가 없으면 그 채널로 보내지 않는다. 발송은 커밋 뒤, 실패하면 5·30·120분 뒤 재시도 후 `FAILED`. 발송 기록은 90일 뒤 정리.

### 관리자: 알림 채널 (SYS_ADMIN)
| API | 내용 |
|------|------|
| `GET /api/v1/admin/notification-channels` | `[{ channel, mode, pending, failed, sent24h, failed24h, lastError, lastErrorAt }]` (받는 사람·본문 없음) |
| `POST /api/v1/admin/notification-channels/{channel}/retry-failed` | 실패 건을 다시 대기로 돌리고 바로 보낸다 → `{ requeued }`. 감사 로그 `NOTIFY_RETRY`. 꺼진 채널은 `400` |
| `POST /api/v1/admin/notification-channels/MAIL/test` `{ to? }` | 테스트 메일 1통을 바로 보낸다 (`to`가 없으면 내 메일) → `{ sent, mode, error }`. SMTP 실패는 `200` + `sent: false`·`error`. 메일 채널이 꺼졌거나 주소가 없거나 형식이 틀렸거나 받는 사람 허용 목록 밖이면 `400`. 감사 로그 `NOTIFY_TEST`(주소 없이 본인 여부·결과) |

- 메일 채널 모드 `notify.channels.mail.mode`: `off` / `log`(가짜) / **`smtp`**(사내 SMTP, `notify.mail.*`). `smtp`인데 서버·보내는 주소가 없으면 서버가 시작하지 않는다.
- **받는 사람 허용 목록** `notify.mail.allowed-recipients`(주소 또는 `@도메인`): 값이 있으면 그 주소로만 메일 발송 행을 만든다(앱 내 알림은 그대로). local 프로필은 목록 없이 `smtp`를 켤 수 없다.

---

## 내 업무 (My Work)

### GET /api/v1/me/work
내가 **활성 참여 중인 사업**의 업무만 보여 준다. 모든 값은 서버에서 계산한다.

```json
{
  "assigned": [
    { "taskId": 14, "projectId": 1, "projectName": "차세대 ERP 구축 프로젝트", "processName": "통합 테스트",
      "name": "통합 테스트 계획 수립", "status": "IN_PROGRESS", "progress": 40,
      "dueDate": "2026-12-05", "dDay": -3, "delayed": false }
  ],
  "dueSoon": [ "...assigned 중 지연이거나 7일 이내 마감" ],
  "pmRisks": [
    { "projectId": 1, "projectName": "차세대 ERP 구축 프로젝트", "status": "CAUTION", "reasons": ["열린 상급 이슈 1건"] }
  ]
}
```

| 필드 | 설명 |
|------|------|
| `assigned` | 나에게 배정된(`assigneeUserId`) 미완료 세부 Task. 지연 → 마감 빠른 순 |
| `assigned[].dDay` | 마감(계획 종료일) 기준 D-day. 공통 규칙대로 음수 = 남은 일수, 0 = 당일, 양수 = 지난 일수. 마감 미정이면 null |
| `dueSoon` | `assigned` 중 지연이거나 7일 이내 마감 |
| `pmRisks` | 내가 활성 PM인 사업 중 상태 신호가 주의·위험인 사업 |
| `mentions` | 최근 14일 나를 멘션한 댓글 `{ commentId, projectId, projectName, targetType, targetId, targetName, authorName, excerpt, createdAt }`. 지금 볼 수 없는 사업의 글은 빠진다 |

---

## 참여자 (Member)

관리(추가·변경)는 **활성 PM 또는 PMO**(기밀 사업 제외). PMO의 관리는 감사 로그에 남는다.

### GET /api/v1/projects/{projectId}/members
참여자 목록 (활성 먼저, 역할 PM → 참여자 → 승인권자 → 외부 순). 조회 권한 필요.

```json
[
  { "memberId": 1, "userId": 1, "username": "kminj", "displayName": "김민준", "deptName": "디지털혁신팀",
    "employmentStatus": "ACTIVE", "role": "PM", "joinedAt": "2026-01-06", "leftAt": null, "active": true }
]
```

### POST /api/v1/projects/{projectId}/members
`{ "userId": 5, "role": "MEMBER", "joinedAt": "2026-12-02", "reason": "선택" }`

- 재직 중인 사용자만. 같은 역할로 이미 활성 참여 중이면 400. `joinedAt` 미지정이면 오늘.
- 사유는 선택. 타임라인 `MEMBER_CHANGED` ("이름 참여 (역할)"), 추가된 사람에게 알림 `MEMBER_ADDED`.

**응답 `201`** · **`400`**: 비재직자·중복 · **`403`**: 관리 권한 없음

### PATCH /api/v1/projects/{projectId}/members/{memberId}
`{ "role": "PM", "leftAt": "2026-12-31", "reason": "필수" }` (role·leftAt 중 바꿀 것만)

- **사유 필수**. 타임라인 `MEMBER_CHANGED` ("이름 역할: 참여자 → PM" 등).
- **활성 PM이 한 명뿐이면** 그 PM의 역할 변경·이탈은 400 ("새 PM을 먼저 지정하세요").
- 이탈일이 투입일보다 앞서면 400. 행은 지우지 않는다.

### GET /api/v1/users?q=
사용자 검색 (참여자 추가용). **활성 PM이거나 PMO인 사람만** (그 외 403). 재직자만, 최대 20건, 최소 항목만.

```json
[ { "userId": 5, "username": "jungha", "displayName": "정하늘", "deptName": "품질팀", "rankName": "선임",
    "affiliations": [ { "company": "HQ", "deptName": "품질팀", "rankName": "선임" } ] } ]
```

---

## 기밀 사업 열람 권한 (Access Grant)

PMO가 이름·상태만 보이는 기밀 사업을 조회하려면 그 사업 **활성 PM의 승인**이 필요하다. 최대 30일, **조회만**(쓰기·관리 없음). 요청·승인·거절·회수는 감사 로그에 남는다.

| API | 누가 | 내용 |
|------|------|------|
| `GET /api/v1/projects/{projectId}/access-grants` | PM(전체), PMO(본인 요청) | 내역 |
| `POST …/access-grants` `{ "reason", "days": 1~30 }` | PMO | 요청. 사업 PM에게 알림 `ACCESS_REQUESTED`. 일반 사업·이미 조회 가능·처리 대기 중이면 400 |
| `PATCH …/access-grants/{grantId}` `{ "decision": "APPROVE"\|"REJECT", "comment" }` | 활성 PM | 승인 시 승인 시점부터 `days`일 유효. 요청자에게 알림 `ACCESS_DECIDED` |
| `POST …/access-grants/{grantId}/revoke` `{ "reason" }` | 활성 PM | 즉시 회수 (사유 필수) |
| `GET /api/v1/access-grants/mine` | PMO | 내가 보낸 요청 전체 `[{ projectName, grant }]` (최신순, 관리자 콘솔) |

```json
{ "grantId": 3, "projectId": 3, "granteeUserId": 7, "granteeName": "윤서준", "requestedReason": "분기 점검",
  "requestedDays": 7, "status": "APPROVED", "decidedByName": "김민준", "decidedAt": "2026-12-02T10:00:00+09:00",
  "decisionComment": null, "expiresAt": "2026-12-09T10:00:00+09:00", "revokedReason": null,
  "requestedAt": "2026-12-02T09:30:00+09:00", "active": true }
```

`status`: `REQUESTED`, `APPROVED`, `REJECTED`, `REVOKED`. `active`: 지금 유효한지 (승인 + 만료 전).

---

## 관리자: 사용자·역할

`SYS_ADMIN`만 (그 외 `403`). 화면은 관리자 콘솔(`/admin`) "사용자·역할" 탭.

### GET /api/v1/admin/users?q=
이름·계정·이메일·부서 검색 (최대 200건). `{ userId, username, displayName, deptName, employmentStatus, roles, email, affiliations }`

### PUT /api/v1/admin/users/{userId}/roles
`{ "roles": ["PMO"], "reason": "필수" }` — 전역 역할을 이 목록으로 바꾼다. 허용: `SYS_ADMIN`, `PMO`, `FINANCE`.
자기 자신의 `SYS_ADMIN`은 해제할 수 없다. 감사 로그 `ROLE_CHANGED` (이전·이후·사유).

---

## 관리자 콘솔: 전체 사업 (PMO)

### GET /api/v1/admin/projects?q=&type=&archived=
**PMO만** (그 외 `403`, SYS_ADMIN 포함). 조회 범위는 대시보드와 같고, **목록 조회는 감사 로그에 남기지 않는다**(결정 A-5). 금액은 없고 집행률만.

| 파라미터 | 값 |
|------|------|
| `q` | 사업명 검색 (대소문자 무시) |
| `type` | `INTERNAL` / `GOV` |
| `archived` | `active`(기본, 보관 제외) / `archived` / `all`. 그 외 `400` |

```json
[ { "projectId": 2, "name": "AI 기반 공정 최적화 기술 개발", "type": "GOV", "securityLevel": "NORMAL", "ownerDeptName": "디지털혁신팀",
    "pms": [ { "userId": 2, "displayName": "이서연" } ], "status": "CAUTION", "reasons": ["…"], "progress": 35,
    "nextObligationDDay": -10, "evidenceMissing": 3, "executionRate": 35.5, "lastEventDate": "2026-12-01",
    "archived": false, "archivedAt": null, "masked": false, "canManage": true } ]
```

- `pms`가 비면 "PM 없음". `masked: true`(기밀 사업)는 `projectId`·`name`·`status`·`archived`만 의미가 있다.
- `canManage`: 보관·PM 지정 버튼 (보관·기밀 사업은 false). 정렬: 보관 안 된 것 먼저 → 이름순.

## 사업 템플릿 (Project Template)

설계: `slice-admin.md` §E (결정 A-7·A-8). 날짜는 **기준점 + 오프셋(일)**: `START` = 협약 시작일(사업 시작일), `END` = 협약 종료일. 종료일 = 시작일 + 기본 기간(개월) − 1일.

| API | 권한 | 내용 |
|------|------|------|
| `GET /api/v1/project-templates?includeInactive=false` | 재직 사용자 (사용 안 함 포함은 PMO) | `[{ templateId, name, projectType, description, defaultMonths, active, processCount, taskCount, milestoneCount, obligationCount, budgetLineCount }]` |
| `GET …/project-templates/{id}` | 재직 사용자 | `{ templateId, name, projectType, description, defaultMonths, active, items: [항목] }` |
| `GET …/project-templates/{id}/preview?start=&months=&end=` | 재직 사용자 | 실제 날짜 `{ start, end, rows: [{ key, kind, parentKey, name, start, end }] }` (비목은 날짜 null) |
| `POST /api/v1/project-templates` → `201` | **PMO** | `{ name, projectType, description?, defaultMonths?, active?, items }` |
| `PUT …/project-templates/{id}` | **PMO** | 같은 본문(null은 유지). **`items`를 보내면 항목을 통째로 바꾼다** (순서 = 정렬). 유형은 바꾸지 않는 것을 권장 |
| `POST …/project-templates/{id}/copy` → `201` | **PMO** | `이름 (복사본)`, 사용 안 함 |
| `POST /api/v1/projects/{projectId}/template` `{ name? }` → `201` | **PMO** (기밀 사업 `403`) | 기존 사업의 공정·Task·마일스톤·의무 일정·비목을 오프셋으로 바꾼 **초안**(사용 안 함). 기준일 = 협약 시작일(없으면 사업 시작일, 둘 다 없으면 `400`). 사업 종료 뒤 의무 일정은 `END` 기준. 의무 일정에 붙은 기본 외 증빙 유형은 추가 증빙으로 |

**항목**

| 필드 | 설명 |
|------|------|
| `key` | 요청 안에서 항목을 가리키는 값 (응답은 항목 ID 문자열). 중복 `400` |
| `kind` | `PROCESS` 공정 / `TASK` 세부 Task / `MILESTONE` / `OBLIGATION` / `BUDGET_LINE`. **사내 템플릿에는 의무 일정·비목 불가** |
| `parentKey` | `TASK`만, 상위 `PROCESS`의 key (필수) |
| `name`, `dept` | 이름(필수), 담당 부서 |
| `anchor` | `START`(기본) / `END` |
| `startOffset` | 공정·Task 시작, 마일스톤·의무 일정 날짜 (비목 외 필수) |
| `endOffset` | 공정·Task 종료 (없으면 시작과 같은 날). 시작보다 앞서면 `400`. Task가 공정 기간을 넘으면 적용할 때 공정을 늘린다 |
| `milestoneType` / `obligationType` | 마일스톤 유형 / 의무 일정 유형(`REPORT`·`SETTLEMENT`·`OUTCOME`·`OTHER`, 필수) |
| `evidenceTypeIds` | `OBLIGATION`만: 기본 증빙 외에 **추가로** 넣을 사용 중 증빙 유형 (결정 A-7). 집행 항목은 템플릿에 없다 |

- 생성·수정·복제·사업에서 만들기는 감사 로그 `TEMPLATE_CHANGED`. 항목 최대 300개, 기본 기간 1~120개월.
- 적용 후에는 보통 사업과 같다. 템플릿을 고쳐도 이미 만든 사업은 바뀌지 않는다.

## 온보딩 브리핑 (Briefing)

설계: `docs/plans/slice-integration.md` §C (결정 I-3·I-4). AI 없이 규칙으로 모은다. **예산 금액은 넣지 않는다.**

### GET /api/v1/projects/{projectId}/briefing?view=pinned|live
조회 권한. 고정본이 있으면 고정본(`pinned`, 기본), `live`면 지금 자동본. 그 외 값은 `400`.

```json
{
  "briefing": {
    "generatedOn": "2026-12-13",
    "overview": { "projectId": 2, "name": "AI 기반 공정 최적화 기술 개발", "type": "GOV", "phase": "실행",
      "startDate": "2026-03-01", "endDate": "2027-02-28", "summary": "…", "ownerDeptName": "디지털혁신팀", "securityLevel": "NORMAL",
      "grant": { "taskNo": "FAKE-2026-R&D-00001", "agency": "가상전담기관", "agreementStart": "2026-03-01", "agreementEnd": "2027-02-28" } },
    "status": { "status": "CAUTION", "reasons": ["…"], "progress": 35,
      "nextMilestone": { "name": "…", "plannedDate": "2026-12-20", "dDay": -7 },
      "nextObligation": { "obligationId": 3, "title": "1차년도 중간보고", "deadline": "2026-12-23", "dDay": -10 } },
    "events": [ { "eventId": 31, "date": "2026-11-20", "type": "DECISION", "summary": "…" } ], "majorEventTotal": 4,
    "decisions": [ { "decisionId": 2, "date": "2026-11-20", "content": "…", "background": "…", "reason": "…", "decider": "김민준" } ],
    "validDecisionTotal": 3,
    "open": { "issues": [ { "issueId": 1, "title": "…", "grade": "HIGH", "targetDate": "2026-12-15", "assignee": "김민준", "overdue": false } ],
      "openIssueTotal": 2, "overdueObligations": 0, "delayedTasks": 1, "evidenceMissing": 3 },
    "documents": [ { "documentId": 5, "title": "…", "source": "URL", "location": "https://…", "refCount": 2 } ],
    "folders": [ { "folderId": 1, "label": "증적자료", "path": "/mnt/nas/…" } ],
    "people": [ { "userId": 1, "name": "김민준", "dept": "디지털혁신팀", "role": "PM", "recentActivity": 5 } ]
  },
  "showing": "PINNED",
  "pinned": { "briefingId": 4, "pinnedAt": "2026-12-01T10:00:00+09:00", "pinnedByName": "김민준", "note": "…" },
  "changesSincePin": 3,
  "canPin": true,
  "history": [ { "briefingId": 4, "pinnedAt": "…", "pinnedByName": "김민준", "note": "…" } ]
}
```

| 필드 | 규칙 |
|------|------|
| `events` | 중요도 2 최신 10건 (날짜 → ID). `majorEventTotal`은 전체 건수 |
| `decisions` | 유효(VALID)만 최신 5건 |
| `open.issues` | 해결 전, 등급(상→중→하) → 목표일(미정은 뒤) → 발생일 5건. `overdue` = 목표일 < 오늘 |
| `open.delayedTasks` | 칸반 카드 기준(세부 Task + 하위 없는 공정) 계획 종료일 경과·미완료 |
| `open.evidenceMissing` / `overdueObligations` | 정부사업만 의미 (사내는 `null` / 0) |
| `documents` | 유효 결정·주요 사건(결정 이벤트 포함)·열린 이슈에 연결된 문서, 연결 수 합산 많은 순 5건 |
| `people` | 활성·재직 참여자, 역할(PM→참여→승인→외부) → 최근 30일 타임라인 기록 수 → 이름. 한 사람은 앞선 역할로 한 번, 최대 12명 |
| `changesSincePin` | 고정 뒤 생긴 중요도 1 이상 타임라인 기록 수 |
| `history` | 고정 이력 최근 10건 (최신순) |
| `canPin` | 활성 PM이고 보관되지 않은 사업 |

### POST /api/v1/projects/{projectId}/briefing/pin
`{ "note"? }` (4000자 이내) → **`200`** 위 형식(고정본). **활성 PM만**, 보관 사업 `403`. 지금 자동본을 JSON으로 저장하고 타임라인 `BRIEFING_PINNED` (`온보딩 브리핑 고정`, 사유 = 메모 첫 줄).

---

## 증적 챗봇 (DocQa)

설계: `docs/plans/slice-evidence-qa.md` (결정 Q-1~Q-12, T-1~T-6, U-1~U-6). **LLM 없이** 질문을 규칙으로 해석해 기존 데이터(증빙·의무 일정·비목·집행)로 답하거나(규칙 응답), 사업 폴더 파일 본문에서 문단을 찾아 준다(본문 검색). 문장은 고정 틀이고 지어내지 않는다. 화면은 Q-b2.

| 공통 | 규칙 |
|------|------|
| 권한 | 사업 **조회 권한**(참여자, 소관 팀장, PMO(일반 사업)). PMO 비참여 조회는 감사 로그 `READ`에 `detail.via = "DOCQA"` |
| 기밀 사업 | 모든 `docqa` API가 **`403`** + `reason: "SECRET"` (참여자 포함, 색인도 없다) |
| 꺼짐 | `docqa.enabled=false`(기본)면 묻기·다시 색인 **`409`** + `reason: "OFF"`. 현황은 `200` + `reasonDisabled: "OFF"` |
| 금액 민감 문단 | 예산 금액 권한자(PM·승인권자·재무·PMO, 기밀 제외)만 검색된다. 그 외에는 SQL에서 빼고 `excludedSensitive`에 수만 |
| 질문 | 1~300자. **저장하지 않고 서버 로그에도 남기지 않는다** (의도·결과 건수·시간만) |
| 금액 (규칙 응답) | 비목·집행 금액은 기존 화면과 같이 `BudgetAmountMasker`를 거친다. 권한이 없으면 문장·목록에서 금액이 빠지고 집행률·상태만 |
| 제한 | 사용자당 분당 20회(`docqa.rate-limit`), 넘으면 **`429`** + `reason: "RATE_LIMIT"` |
| 보관 사업 | 묻기·현황은 된다. 다시 색인은 `403` |

### POST /api/v1/projects/{projectId}/docqa/ask
`{ "question": "검수조서 납품일 어디 있어?", "action"?: { intent, q, targetType, targetId, evidenceTypeId } }`

- `action`은 응답의 `choices[]`·`followUps[]` 버튼을 누를 때 그 버튼의 `action`을 그대로 보낸다(질문 해석을 건너뛴다). `question`에는 버튼 이름을 넣는다.
  - `intent`가 null: `q`를 새 질문으로 해석한다 (추천 질문)
  - `FILE_SEARCH`: `q`로 본문 검색 ("본문에서도 찾기")
  - 규칙 의도: `targetType`(`PAYMENT`·`OBLIGATION`·`BUDGET_LINE`)·`targetId`·`evidenceTypeId`로 범위를 정한다. 그 사업에 없는 대상은 `404`, 모르는 의도·대상 종류는 `400`

**질문 해석** (설계 §C): 동의어(`docqa.synonyms`) 치환 → 그 사업의 이름 사전(증빙 유형 이름·별칭, 집행 항목, 의무 일정, 비목)에서 대상 찾기(긴 이름 우선, 없으면 이름 일부) → 시기(이번 주·이번 달·다음 달·n월·올해) → 단서 단어(`docqa.intents`, 비우면 코드 기본값)로 의도. 해석하지 못하면 본문 검색.

| `intent` | 단서 예 | 답 (`items[].kind`) |
|------|------|------|
| `EVIDENCE_MISSING` | 누락, 빠진, 미제출 | 누락 증빙 (`EVIDENCE`), 범위가 없으면 비목별 건수. 이어 묻기 "확인 대기 증빙 보기" |
| `EVIDENCE_UNCONFIRMED` | 확인 안 된, 확인 대기 | 제출됐지만 확인완료가 아닌 증빙 (`EVIDENCE`) |
| `EVIDENCE_FIND` | 증빙 유형 이름, 또는 집행·의무 일정 + "증빙" | 증빙 상태 (`EVIDENCE`)와 연결 파일 (`FILE`: NAS는 `fileKey`, URL은 `url`). 증빙 유형 없이 대상이 여럿이면 **되묻기**(`choices[]`, 최대 5개) |
| `OBLIGATION_NEXT` | 기한, 보고, 정산 | 미완료 의무 일정 (`OBLIGATION`), 기한 초과 먼저, D-day·남은 증빙. 이어 묻기 "증빙 누락 보기" |
| `BUDGET_LINE_STATUS` | 집행률, 남은 예산, 비목 이름 | 비목 집행률·건수 (`BUDGET_LINE`), 금액은 권한자만 |
| `PAYMENT_STATUS` | 집행, 지급, 지연, 선금·중도금·잔금, 집행 항목 이름 | 상태·계획일·실집행일 (`PAYMENT`), 1건이면 증빙 누락 수(정부사업), 금액은 권한자만 |
| `HELP` | 도움말, 뭘 물어 | 추천 질문 버튼 (`choices[]`) |
| `FILE_SEARCH` | 내용, 적힌, "회의록에서 …", 그 외 | 본문 검색 (`passages[]`) |

- 증빙·의무 일정·비목 의도는 **정부사업만**. 사내 사업에서는 `intent: FILE_SEARCH` + "정부사업에서만 물어볼 수 있습니다…" 안내와 본문 검색 결과.
- 증빙 유형 이름이 있어도 대상이 아닌 단어가 남으면("검수조서 **납품일**"), 또는 "회의록**에서**"처럼 문서를 가리키면 본문 검색.
- 규칙 응답 뒤 `followUps[]`에 **"본문에서도 찾기"**(`FILE_SEARCH`, 원래 질문)가 붙는다. 목록은 앞 10건만, 문장에 전체 건수를 쓴다.

**규칙 응답 예** (`items[]`는 `{ kind, refId, label, sub, status, fileKey, path, url }`, `refId`는 증빙 항목·의무 일정·집행 항목·비목·문서 링크 ID)
```json
{
  "intent": "EVIDENCE_FIND",
  "message": "가상 서버 도입 선금의 세금계산서는 제출되어 확인을 기다리고 있습니다. 연결된 파일 1개를 아래에 붙였습니다.",
  "items": [
    { "kind": "EVIDENCE", "refId": 31, "label": "가상 서버 도입 선금 · 세금계산서", "sub": "집행 항목 · 2026-11-26 · 가상 연구장비비",
      "status": "SUBMITTED", "fileKey": null, "path": null, "url": null },
    { "kind": "FILE", "refId": 9, "label": "가상 세금계산서", "sub": "https://gw.example.internal/fake/tax", "status": null,
      "fileKey": null, "path": null, "url": "https://gw.example.internal/fake/tax" }
  ],
  "passages": [], "choices": [],
  "followUps": [ { "label": "본문에서도 찾기", "action": { "intent": "FILE_SEARCH", "q": "가상 서버 도입 세금계산서 어디 있어?", "targetType": null, "targetId": null, "evidenceTypeId": null } } ],
  "excludedSensitive": 0
}
```

**본문 검색 예**

```json
{
  "intent": "FILE_SEARCH",
  "message": "파일 본문에서 관련 문단 1개를 찾았습니다. 판단은 원본을 확인하세요.",
  "items": [],
  "passages": [
    { "fileName": "가상 검수조서.pdf", "path": "/mnt/nas/…/가상 검수조서.pdf", "fileKey": "df2a…", "locator": "p.2",
      "text": "가상 장비 검수조서. 납품일은 2026-05-10이며 …", "matches": [ { "start": 6, "length": 4 }, { "start": 12, "length": 3 } ] }
  ],
  "choices": [],
  "followUps": [],
  "excludedSensitive": 0
}
```

| 필드 | 설명 |
|------|------|
| `intent` | 위 표의 의도. 본문 검색이면 `FILE_SEARCH` |
| `message` | 고정 틀 문장. 결과 없음·폴더 없음·색인 없음·금액 제외·검색어 없음(꼬리말과 1글자뿐)을 구분해 안내 |
| `passages[]` | 상위 5개, **한 파일에서 최대 2개**. `text`는 문단(최대 500자), `locator`는 위치(`p.3`·`시트 집행내역`·`슬라이드 2`, 없으면 null), `matches`는 `text` 안의 강조 위치. `fileKey`로 기존 파일 열기(`/api/files/stream`, OnlyOffice — 권한 재검사) |
| `items[]` | 규칙 응답 목록 (본문 검색이면 빈 배열) |
| `choices[]` | 되묻기·추천 질문 버튼 `{ label, action }`. 있으면 답 대신 고르게 한다 |
| `followUps[]` | 이어 묻기 버튼 `{ label, action }` |
| `excludedSensitive` | 금액 권한이 없어 뺀 문단 수 |

- 검색: 질문에서 꼬리말(`docqa.stopwords`)을 빼고 색인과 같은 2글자 토큰을 만들어 하나라도 맞는 문단을 찾는다. 점수 = DB 순위(`ts_rank_cd`) + 질문 단어가 띄어쓰기 무시하고 그대로 있으면 가산 + 파일명 일치 가산.

**`400`**: 질문 없음·300자 초과, 모르는 `action.intent`·`targetType` · **`403`**: 조회 권한 없음, 기밀 · **`404`**: 그 사업에 없는 `action` 대상 · **`409`**: 꺼짐 · **`429`**: 질문 수 초과

### GET …/docqa/status
조회 권한. `{ enabled, indexed, pending, failed, skipped, lastIndexedAt, reasonDisabled, canReindex, suggestions }`

- `reasonDisabled`: `OFF`(꺼짐) / `NO_FOLDER`(등록 폴더 없음) / null
- `canReindex`: 다시 색인·실패 목록 버튼 (활성 PM, 보관 아님)
- `suggestions`: 첫 화면 추천 질문 (정부사업·사내 사업이 다르다)

### GET …/docqa/files?status=FAILED|SKIPPED
**활성 PM만.** 색인되지 않은 파일 `[{ fileId, fileName, path, status, skipReason, error, sizeBytes, modifiedAt }]` (경로순, 최대 1,000건). 기본 `FAILED`, 그 외 값은 `400`.

| `skipReason` | 뜻 |
|------|------|
| `UNSUPPORTED` | 지원하지 않는 형식 (지원: PDF, DOCX·DOC, XLSX·XLS, PPTX·PPT, HWP, HWPX, TXT·CSV·MD) |
| `TOO_LARGE` | 크기 상한(`docqa.index.max-file-mb`, 기본 50MB) 초과 |
| `NO_TEXT` | 본문 없음 (스캔 PDF·빈 문서) |
| `FILE_LIMIT` | 사업당 파일 수 상한(기본 5,000개) 초과 |

`error`는 실패 요약(오류 종류 + 메시지 앞부분, 본문 없음) 또는 메모(본문이 글자 수 상한에서 잘림).

### POST …/docqa/reindex
**활성 PM만**, 보관 사업 `403`, 꺼짐 `409`. 사업 전체를 다시 추출하도록 표시하고 **`202`**. 커밋 뒤 색인 작업이 그 사업을 훑는다.

### PATCH /api/v1/projects/{projectId}/folders/{folderId}/amount-sensitive
`{ "amountSensitive": true, "reason"? }` → `200` 폴더 (`ProjectFolderResponse`). **활성 PM만**, 보관 사업 `403`.
"예산 자료 폴더"로 표시하면 그 아래 파일의 문단은 예산 금액 권한자만 검색된다 (Q-5). 타임라인 `FOLDER_CHANGED` (`NAS 폴더 예산 자료 표시 켬: 이름`, 사유 선택). 폴더 목록 응답에 `amountSensitive`가 있다.

### 관리자 (SYS_ADMIN, 사업 내용 없음)
| API | 내용 |
|------|------|
| `GET /api/v1/admin/docqa` | `{ enabled, queueLength, failedTotal, projects: [{ projectId, indexed, pending, failed, skipped, chunks }], questions: { since, total, unrecognized, byIntent } }` — 사업 ID와 건수만. `questions`는 서버 메모리 통계(재시작하면 0, 결정 U-3), `unrecognized` = 규칙으로 해석하지 못해 본문 검색으로 간 질문 수(버튼 제외) |
| `POST /api/v1/admin/docqa/estimate` | 첫 색인 전 미리보기: `{ projects: [{ projectId, files, supported, unsupported, tooLarge, overLimit, supportedBytes }], byExtension: { "pdf": 12 }, totalBytes, supportedBytes }`. 색인 대상 사업(기밀·보관 제외)의 폴더를 훑어 **세기만** 한다(본문을 읽지 않고, 파일명을 내보내지 않음). 꺼져 있어도 된다 |

---

## 법인카드 (WA)

설계: `docs/plans/slice-wa.md` (결정 C-1~C-34, 가정 A-1~A-12). **WA-a(수집)·WA-b(매칭·적요·잔액)·WA-c1(증적 기안)까지 구현.**

| 공통 | 규칙 |
|------|------|
| 켜기 | `wa.client` = `none`(기본) / `fake`(local·테스트). `none`이면 현황은 `enabled: false`, 나머지는 **`409`** + `reason: "OFF"`. 실제 연결(`http`)은 명세서를 받은 뒤 |
| 기밀 사업 | 모든 WA API가 **`403`** + `reason: "SECRET"` (C-9, 참여자 포함) |
| 보관 사업 | 조회는 된다. 등록·해제·가져오기는 `403` |
| 카드번호 | **뒤 4자리만** 저장·표시. WA가 전체 번호를 보내도 숫자만 남겨 뒤 4자리로 자른다 (A-3) |
| 금액 | 예산 금액 권한자(PM·승인권자·재무·PMO) 또는 **그 카드의 소지자**만 (C-13). 그 외 `amount: null`·`amountMasked: true`. 원 단위 |

### GET /api/v1/projects/{projectId}/wa/status
조회 권한. `{ enabled, canManageCards, canSync, activeCards, lastSyncedAt, canDraft, draftUrl }`

- `canManageCards`: 카드 등록·해제 버튼 (활성 PM, 보관 아님, 켜짐)
- `canSync`: 지금 가져오기 버튼 (활성 PM 또는 이 사업 활성 카드의 소지자, 보관 아님, 켜짐)
- `canDraft`: 증적 기안 (활성 PM, 보관 아님, 켜짐). `draftUrl`: 그룹웨어 기안 API 주소(`wa.draft.url`) — 기안 권한자에게만, 없으면 null(HTML 복사 방식만)

### 카드
| API | 권한 | 내용 |
|------|------|------|
| `GET …/wa/cards` | 조회 | `[{ cardId, last4, holderUserId, holderName, alias, active, label }]` (활성 먼저). `label` = `1234 · 김가상 · 연구장비 구매용` |
| `POST …/wa/cards` `{ last4, holderUserId?, holderName?, alias? }` → `201` | **활성 PM** | 소지자는 그 사업 **활성 참여자**(재직). 공용 카드는 `holderUserId` 없이 `holderName`. 타임라인 `WA_CARD_CHANGED` (`법인카드 등록: 1234 · 김가상`) |
| `PATCH …/wa/cards/{cardId}` `{ alias?, active?, reason? }` | **활성 PM** | 별칭(기록 없음), 해제(`active: false`, **사유 필수**), 다시 사용. 해제·다시 사용은 `WA_CARD_CHANGED`. 지우지 않는다 |

- **겹침 (C-3)**: 사업 안 활성 카드는 (뒤 4자리, 소지자)가 겹치지 않는다. 공용 카드는 뒤 4자리당 1장. `wa.holder-in-response=false`(WA 응답에 소지자가 없음)이면 같은 뒤 4자리는 1장만.
- 같은 카드를 여러 사업에 등록할 수 있다. 거래는 한 번만 저장되고 등록한 모든 사업에서 보인다 (C-2).

### GET …/wa/transactions?status=&cardId=&match=
조회 권한. `{ items: [거래], limitedView, needsBudgetLine, budgetLines, subItemSuggestions }` (최신순, 최대 500건)

```json
{ "items": [ { "txnId": 7, "usedOn": "2026-12-14", "last4": "0001", "cardId": 3,
    "cardLabel": "0001 · 이서연 · 가상 장비용", "merchant": "가상 연구소모품몰", "amount": 348000, "vatAmount": null,
    "amountMasked": false, "waStatus": "PENDING", "waDocNo": "FAKE-WA-A-0102", "accountName": "가상 소모품비",
    "sapSummary": null, "syncedAt": "2026-12-16T05:00:01+09:00", "matched": true, "budgetLineId": 4,
    "budgetLineName": "연구재료비", "summary": "가상 시약 구매", "subItem": "시약", "paymentId": null,
    "stage": "PLANNED", "canEdit": true } ],
  "limitedView": false, "needsBudgetLine": true, "budgetLines": [ { "lineId": 4, "name": "연구재료비" } ],
  "subItemSuggestions": ["시약"] }
```

- 보이는 거래 = **이 사업에 매칭된 거래**(조회 권한자 모두) + **미매칭 거래**(활성 PM은 사업 카드 전체, 카드 소지자는 자기 카드). 다른 사업에 매칭된 거래는 빠진다 (C-23). `limitedView: true` = 미매칭 거래 일부만 보이는 사용자.
- `waStatus`: `PENDING` 결재 전 / `APPROVED` 결재완료 / `REJECTED` 반려 / `CANCELED` 취소. `match`: `MATCHED` / `UNMATCHED`. 그 외 값은 `400`.
- `stage` (계산): `UNMATCHED` 미매칭 / `PLANNED` 집행 예정(매칭 + 결재 전) / `CONFIRMED` 집행 확정(매칭 + 결재완료) / `EXCLUDED` 제외(반려·취소).
- `usedOn`은 날짜만 (SAP가 사용일만 준다, C-16). `vatAmount`는 금액과 같은 마스킹. `sapSummary`는 SAP 적요(읽기 전용), `summary`는 플랫폼 적요.
- `canEdit`: 미매칭 거래는 활성 PM·소지자, 매칭된 거래는 쓰기 권한(PM·참여자)·소지자 (보관 사업·꺼짐·**기안이 걸린 거래**면 false).
- `draftId`·`draftStatus`: 이 거래를 잠근 증적 기안과 그 상태. `draftBlock`: 증적 기안에 넣을 수 없는 이유(넣을 수 있으면 null) — 화면 선택 칸 툴팁.
- `subItemSuggestions`: 이 사업에서 쓴 세목 (많이 쓴 순 50개, C-20).

### PUT …/wa/transactions/{txnId}
`{ "budgetLineId"?, "summary"?, "subItem"? }` → **`200`** 거래 (위 `items[]`와 같은 형식). 이 사업으로 매칭하고 **보낸 값으로 모두 바꾼다**(비운 값은 비움).

| 검사 | 결과 |
|------|------|
| 정부사업인데 비목 없음·이 사업 협약의 비목 아님·협약 비목 없음 | `400` |
| 사내 사업인데 비목 있음 | `400` |
| 적요 200자·세목 50자 초과 | `400` |
| 미매칭 거래를 PM·소지자가 아닌 사람이, 매칭된 거래를 참여자·소지자가 아닌 사람이 | `403` |
| 이 사업 카드의 거래가 아님, 다른 사업에 매칭됨 | `404` |
| 증적 기안이 걸린 거래 (해제도 같음, C-34) | `400` |
| 보관 사업 `403`, 기밀 `403 SECRET`, 꺼짐 `409 OFF` | |

| 변경 | 사유 | 타임라인 |
|------|------|------|
| 첫 매칭 | 없음 | `WA_TXN_MATCHED` (`가맹점 거래를 비목 X에 연결`, 사내는 `…사업에 연결`), 중요도 0 |
| 비목 변경 | 없음 | `WA_TXN_MATCHED` (`가맹점 거래 비목 변경: A → B`), 중요도 0. 집행 항목 비목도 바뀐다 |
| 적요·세목 | 없음 | `WA_MEMO_SAVED` (`가맹점 거래 적요 저장`, 전·후 상태에 본문), 중요도 0 |

- **결재완료 거래**는 매칭과 함께 집행 항목이 생긴다 (아래 "집행 항목 연동").
- 적요·세목은 플랫폼에만 저장한다. WA에 쓰는 API가 없다 (C-19).

### DELETE …/wa/transactions/{txnId}/match
`{ "reason"? }` → **`204`**. 매칭 해제. 권한은 매칭된 거래 고치기와 같다. **집행 항목이 있으면 사유 필수**(`400`), 집행 항목(댓글·첨부·증빙 연결 포함)을 지우고 `PAYMENT_DELETED`. 타임라인 `WA_TXN_UNMATCHED` (중요도: 집행 항목이 있었으면 1, 없으면 0). 적요·세목은 남는다. 다른 사업으로 옮기려면 풀고 그 사업에서 다시 매칭한다.

### 집행 항목 연동 (WA-b)

| 경우 | 처리 | 타임라인 (출처 AUTO) |
|------|------|------|
| 매칭 + 결재완료, 집행 항목 없음 | 집행 항목 생성: `source=WA`, 구분 `OTHER`, 주체 `OWN`, 이름 `가맹점 (카드 1234)`, 계획일 = 실집행일 = 사용일, 계획금액 = 집행금액, 비목 = 매칭 비목, 결재 문서 번호 = 원 결재 문서 번호 | `PAYMENT_EXECUTED` (사유 `법인카드 결재완료 (WA)`) |
| 결재완료 거래의 사용일·금액이 WA에서 바뀜 | 집행 항목 날짜·금액을 고친다 | `PAYMENT_CHANGED` (사유 `WA 값 변경`) |
| 집행 항목이 있는데 결재완료가 아니게 됨(취소·반려·결재 전) | **지우지 않고** 입력 확인(`checkFlag`)을 켜서 합계에서 뺀다. 활성 PM에게 알림 `WA_TXN_CHANGED` (금액 없음) | `PAYMENT_CHANGED` (사유 `WA 상태 변경`) |

- 수집할 때 WA 값이 바뀐 매칭 거래마다 맞춘다. 기밀·보관 사업은 건드리지 않는다.
- **WA 집행 항목 잠금 (C-22)**: `PUT …/payments/{id}`에서 계획일·계획금액·실집행일·집행금액·비목을 바꾸면 `400`. 이름·구분·주체·결재 문서·메모·입력 확인은 기존 규칙대로. `DELETE …/payments/{id}`는 `400`(법인카드 탭에서 연결 해제).
- 세금계산서 등 기본 증빙은 넣지 않는다. 증적 결재 문서 증빙은 WA-c (C-7).
- 타임라인 `refType` `WA_TXN`은 금액 마스킹 대상이다.

### 잔액 (예정·예상 잔액)
- `GET …/grant`: `lines[].pendingMillion`(집행 예정액 = 그 비목에 매칭된 결재 전 거래 중 집행 항목이 없는 것의 합), `lines[].expectedRemainingMillion`(예산 − 집행 − 예정, 음수 허용), 합계 `pendingMillion`·`expectedRemainingMillion`.
- `GET …/budget`: `balance { remainingMillion, pendingMillion, pendingCount, expectedRemainingMillion }` — **필터와 무관한 사업 전체** 기준. 잔액 = 계획 총액 − 집행 총액(입력 불완전 항목 제외), 예상 잔액 = 잔액 − 예정액 (사내 사업 C-10).
- 금액은 `BudgetAmountMasker`를 거친다. 권한이 없으면 금액 `null`, `pendingCount`만.

### 증적 기안 (WA-c1)

설계 §F-5 (결정 C-26~C-34). 그룹웨어 기안 API는 **사용자 PC의 그룹웨어 쿠키로 인증**하므로 플랫폼 서버가 아니라 **브라우저가 부른다**. 서버는 조건 검사·거래 잠금·본문 생성·감사 로그를 맡고, 브라우저가 결과를 알려 준다. 결재 상태 조회 API가 없어 결과는 PM이 표시한다.

| API | 권한 | 내용 |
|------|------|------|
| `GET …/wa/drafts` | 조회 | 기안 목록 (최신순 100건, 본문·금액 없음) |
| `POST …/wa/drafts/preview` `{ txnIds }` | **활성 PM** | `{ html, previewHash, txnCount, warnings }`. 저장·바깥 호출 없음 |
| `POST …/wa/drafts` `{ txnIds, previewHash }` → `201` | 활성 PM | 예약: 거래를 잠그고 다시 검사, 본문 해시가 미리보기와 다르면 **`409` `reason: "CHANGED"`**. → `{ draft, html, empNo, originId, url }` |
| `GET …/wa/drafts/{id}/html` | 활성 PM | 같은 형식 (다시 보내기·HTML 복사). `url`은 예약(`PENDING`) 상태에서만 |
| `POST …/wa/drafts/{id}/sent` `{ via: "API"\|"MANUAL", docNo? }` | 활성 PM | `PENDING` → `DRAFTED`. 이미 올라간 기안은 비어 있는 문서 번호만 채운다(기록 없음) |
| `POST …/wa/drafts/{id}/cancel` `{ reason }` | 활성 PM | `PENDING` → `CANCELED` (사유 필수), 거래 잠금 해제 |
| `POST …/wa/drafts/{id}/decision` `{ decision: "APPROVED"\|"REJECTED", reason? }` | 활성 PM | `DRAFTED`에서만. 반려는 사유 필수, 거래 잠금 해제·증빙 미제출로 |

- 기안할 수 있는 거래: 이 사업에 연결 + WA 결재완료 + (정부사업) 비목 + 적요 + 세목 + 걸린 기안 없음. 한 기안에 최대 50건. 아니면 `400`(거래별 이유), 다른 사업 거래 `404`.
- 상태: `PENDING`(예약, 올라갔는지 확인 전) / `DRAFTED`(올라감) / `APPROVED`(결재완료) / `REJECTED`(반려) / `CANCELED`(취소). `PENDING`·`DRAFTED`·`APPROVED` 동안 거래가 잠긴다. 자동 재시도는 없다(그룹웨어에 멱등 키가 없다).
- **브라우저 호출**: `POST url`, `credentials: include`, JSON `{ empNo, originId(숫자), html }`. 2xx이고 본문 `success`가 `false`가 아니면 성공 → `sent { via: "API" }`. 실패하면 화면이 HTML 복사 → 직접 기안 → `sent { via: "MANUAL", docNo }` 또는 `cancel`로 안내한다. 그룹웨어가 플랫폼 주소에서 오는 쿠키 포함 요청(CORS)을 허용해야 한다.
- 기안자 사번 = 누른 PM의 대표 사번(없으면 `400`), `originId` = `wa.draft.origin-id`(기본 2897). 양식은 `wa-templates/gov.html`·`internal.html`(`wa.draft.template-dir`로 교체, `docs/templates/README.md`).
- 증빙: 정부사업 WA 집행 항목에 `WA_EVIDENCE_DOC`(증적 결재 문서)가 미제출로 들어가고, 올라가면 제출(파일 없이), 반려되면 미제출. 확인완료는 증빙 체크리스트에서 PM·PMO.
- 타임라인: `WA_EVIDENCE_DRAFTED`·`WA_EVIDENCE_APPROVED`·`WA_EVIDENCE_REJECTED`(중요도 1), `WA_EVIDENCE_CANCELED`(0), ref `WA_DRAFT`, 금액 없음. 감사 로그 `WA_DRAFT`(`detail.step` = `RESERVED`·`SENT`·`CANCELED`·`APPROVED`·`REJECTED`, 기안 ID·건수, 본문·금액 없음).

### POST …/wa/sync
지금 가져오기. **활성 PM**(사업 카드 전체) 또는 **카드 소지자**(자기 카드). 그 외 `403`. WA 호출 실패는 **`502`** + `reason: "WA_ERROR"`.
→ `{ cards, fetched, created, updated, skippedHolder, unknownStatus, skippedCurrency }`

- 최근 `wa.sync.lookback-days`(기본 60)일을 받는다. 거래 키(뒤 4자리 + 사용일 + 카드 승인번호, 승인번호가 없으면 해시 — C-15·C-4)로 한 번만 저장하고 바뀐 것만 고친다. 매칭 값은 수집이 건드리지 않는다.
- `skippedHolder`: 뒤 4자리는 같지만 등록된 소지자의 거래가 아니어서 저장하지 않은 수. `unknownStatus`: `wa.status-mapping`에 없는 WA 상태 코드라 건너뛴 수 (서버 로그 WARN). `skippedCurrency`: 원화(KRW)가 아니라 건너뛴 수 (C-17).
- 금액은 원 단위로 반올림해 저장한다 (SAP는 `4000.00`처럼 준다).
- 매일 배치: `wa.sync.enabled=true`면 `wa.sync.cron`(기본 05:00)에 모든 활성 카드(기밀·보관 사업 제외)를 받는다.

---

## 연동 API (Integration)

설계: `docs/plans/slice-integration.md` §A·§B·§D (결정 I-2·I-5·I-6·I-7). Base URL `/api/integration/v1`. 사내 LLM 허브·회의록 파이프라인·그룹웨어 전용.

### 인증
| 헤더 | 설명 |
|------|------|
| `Authorization: Bearer <토큰>` | 클라이언트 토큰. 서버 설정 `integration.clients[].token-sha256`(SHA-256 16진수)와 비교. 없거나 틀리면 **`401`** + `WWW-Authenticate: Bearer` |
| `X-Integration-User: <로그인 계정>` | **필수** 요청 사용자. 없으면 **`400`**, 없는 계정·재직 아님 **`403`** |

- 클라이언트 scope: `read`(GET) / `write-events`(`POST …/events/*`) / `write-weekly`(`PUT …/weekly`). 범위 밖 **`403`**.
- 이후 권한 판정은 일반 API와 같다(요청 사용자 기준). 일반 로그인·`X-Dev-User`로는 이 경로에 들어올 수 없다.
- **기밀 사업은 제외**: 목록에서 빠지고, 조회·등록은 `404`. **예산 금액 없음**: 타임라인 전·후 상태의 금액도 지운다.
- 비참여자 접근의 감사 로그 `detail`에 `"via": "<클라이언트 ID>"`가 붙는다. 호출마다 INFO 로그(클라이언트·사용자·경로·상태), 거부는 WARN.
- 응답의 화면 링크는 `integration.web-base-url` + `/projects/{id}/…`.

### 조회
| API | 응답 |
|------|------|
| `GET /projects?q=&type=&status=` | `[{ projectId, name, type, phase, startDate, endDate, status, reasons, progress, openIssueCount, nextMilestone{name, plannedDate, dDay}, nextObligation{title, deadline, dDay}, evidenceMissing, url }]` (마스킹 행 없음) |
| `GET /projects/{id}` | `{ project: (위 행), summary, ownerDeptName, people: [{ userId, name, dept, role }], recentEvents: [{ eventId, date, type, summary }] }` |
| `GET /projects/{id}/timeline?from=&to=&types=&q=&major=&page=&size=` | `{ url, data: (타임라인 API 응답, 금액 제외) }` |
| `GET /projects/{id}/decisions?validOnly=` | `{ url, data: [결정] }` |
| `GET /projects/{id}/issues?status=open\|closed\|all` | `{ url, data: [이슈] }` |
| `GET /projects/{id}/obligations` | `{ url, data: [의무 일정] }` (정부사업 아니면 `404`) |
| `GET /projects/{id}/budget-rate` | `{ executionRate, delayed, totalCount, url }` (금액 없음) |
| `GET /projects/{id}/briefing` | `{ url, data: (브리핑 본문, 지금 자동본) }` |

### 등록
| API | 본문 | 기록 |
|------|------|------|
| `POST /projects/{id}/events/meeting` | `{ externalId?, date?, title, summary?, url? }` | 타임라인 `MEETING` (`회의: 제목`, 사유 = 요약), 링크는 이벤트 첨부 |
| `POST /projects/{id}/events/approval` | `{ externalId?, date?, docNo, title, url?, paymentId? }` | `APPROVAL_DONE` (`결재 완료: 제목 (문서번호)`). `paymentId`의 결재 문서 번호·링크가 **둘 다 비어 있으면** 채운다 |
| `PUT /projects/{id}/weekly` | 주간 업데이트와 같음 | 주간 업데이트 규칙 그대로 |

- 응답 `{ eventId, created, url }`: 새로 만들면 **`201`**, 같은 `externalId`(사업 안에서 유일, 100자 이내)로 이미 받았으면 **`200`** `created: false`.
- 출처 `AUTO`, 중요도 1, 작성자 = 요청 사용자, 날짜 = `date`(미래 `400`, 없으면 오늘). 링크는 http·https만.
- 요청 사용자에게 **쓰기 권한**(PM·참여자)이 있어야 한다. PMO는 업무 내용을 쓰지 않는다(`403`, D-2).

### GET /api/v1/admin/integration-clients
SYS_ADMIN만. `[{ id, scopes, tokenConfigured }]` — 토큰·해시는 내보내지 않는다. 관리자 콘솔 "연동" 탭.

---

## 관리자 콘솔: 감사 로그 (SYS_ADMIN)

### GET /api/v1/admin/audit-logs?from=&to=&actor=&action=&projectId=&page=&size=
**SYS_ADMIN만** (결정 A-4). 최신순.

| 파라미터 | 설명 |
|------|------|
| `from`, `to` | **필수** (ISO date, 포함). `to < from`이거나 1년 넘으면 `400` |
| `actor` | 행위자 계정·이름 부분 일치 |
| `action` | `READ`, `WRITE`, `MANAGE`, `DOWNLOAD`(비참여자·기밀 사업 파일 내려받기), `ACCESS_*`(`ACCESS_EXPIRED` = 열람 권한 만료, 행위자 `system`), `ROLE_CHANGED`, `EXPORT`, `EVIDENCE_TYPE_CHANGED`, `SECURITY_CHANGED`, `AUDIT_VIEWED`, `TEMPLATE_CHANGED`, `DENIED`, `EHR_SYNC_RUN`, `NOTIFY_RETRY`, `NOTIFY_TEST`, `LOGIN`, `LOGIN_FAILED`, `LOGOUT`, `WA_DRAFT`(법인카드 증적 기안) |
| `projectId` | 사업 ID |
| `page`, `size` | 0부터, 기본 50, 최대 200 |

```json
{ "items": [ { "auditId": 91, "occurredAt": "2026-12-12T10:00:00+09:00", "actorUserId": 7, "actorUsername": "yoonsj",
    "actorName": "윤서준", "action": "READ", "projectId": 1, "projectName": "차세대 ERP 구축 프로젝트", "basis": "PMO",
    "target": "GET /api/v1/projects/1", "detail": null } ],
  "total": 1, "page": 0, "size": 50 }
```

- 사업은 **ID·이름만** (사업 내용 비열람 원칙). `detail`은 JSON 문자열.
- `DENIED`: 권한 거부 시도. `detail.required` = `PROJECT`(사업 권한) / `PMO` / `SYS_ADMIN` / `PM_OR_PMO` / `ACTIVE_USER`(미등록·휴직·퇴사 계정, `actorUserId` 없을 수 있음). `EHR_SYNC_RUN`: 관리자가 직접 돌린 e-HR 동기화 (`dryRun`·`runId`·`status`).
- 감사 로그는 **추가만** 된다. DB 트리거가 `UPDATE`·`DELETE`를 거부한다(V17).
- 이 조회 자체도 감사 로그 `AUDIT_VIEWED`(조건 포함)로 남는다. 같은 사람 10분에 1건.

---

## 관리자: e-HR 동기화

`SYS_ADMIN`만 호출할 수 있다 (그 외 `403`).

### POST /api/v1/admin/ehr-sync?dryRun=false
동기화 즉시 실행 (매일 02:00 배치와 같은 절차). **응답 `200`**: 실행 결과(아래 형식 1건)

- 순서: e-HR 조회 → **스테이징**(받은 값 그대로, 최근 7회차 보관) → **검증** → 안전장치 → 반영 (설계: `docs/plans/slice-ehr-db.md` §2)
- `dryRun=true`: 검증·안전장치까지 하고 **반영하지 않는다.** 생성·갱신·회수·부서 이동 건수는 **예정** 건수이고, 사용자·참여·알림·타임라인은 바뀌지 않는다. 첫 이관과 설정 변경 뒤 먼저 실행한다

### GET /api/v1/admin/ehr-sync/runs
최근 실행 이력 20건 (최신순).

```json
[
  {
    "runId": 31,
    "startedAt": "2026-11-26T02:00:00+09:00",
    "finishedAt": "2026-11-26T02:00:07+09:00",
    "status": "SUCCESS",
    "dryRun": false,
    "fetchedCount": 1520,
    "createdCount": 3,
    "updatedCount": 12,
    "revokedCount": 1,
    "deptChangedCount": 4,
    "failedCount": 0,
    "message": "미매칭 2명"
  }
]
```

| `status` | 설명 |
|------|------|
| `SUCCESS` | 반영 완료 (`failedCount`가 있으면 일부 사용자 실패). `dryRun`이면 계산만 끝남 |
| `FAILED` | e-HR 조회 실패. DB 변경 없음, 플랫폼은 기존 데이터로 계속 동작 |
| `ABORTED` | 검증(매핑에 없는 재직상태 코드, 사번 중복, 필수값 누락이 한도 초과)이나 안전장치(빈 목록, 건수 급감, 대량 회수)에 걸려 중단. DB 변경 없음 (스테이징만 남음) |
| `RUNNING` | 실행 중 (다른 실행은 건너뜀) |

- `message` 예: `미매칭 2명`, `필수값 누락 1명 제외`(사번·이름·부서코드가 빈 행은 `max(5명, 1%)` 이하면 그 행만 건너뜀), `로그인 계정 중복 2명 제외`(재직자끼리 로그인 계정이 겹치면 사번으로 연결된 계정이 없는 사람은 만들지 않음), `계정 없는 퇴직자 2436명 생성 안 함`(로컬 계정이 없는 퇴직자는 만들지 않음, 기존 계정의 퇴직은 회수), `매핑에 없는 재직상태 코드: X9(1명) — ehr.mapping.status에 추가한 뒤 다시 실행`

---

## NAS 파일·OnlyOffice 접근 권한

| 호출자 | 경로 | 검사 |
|------|------|------|
| 브라우저 | `GET /api/files/stream?key=` | 키가 속한 사업 조회 권한 (`403`). 로그인 세션이 없으면 `401` (Bearer 토큰이 있는 문서 서버 요청만 인증 없이 통과) |
| 브라우저 | `GET /api/v1/onlyoffice/config?key=&mode=view\|edit` | `view` → 조회 권한, `edit` → 쓰기 권한. 응답에 설정 전체를 서명한 `token`(JWT) 포함 |
| OnlyOffice 서버 | `GET /api/files/stream?key=` | `Authorization: Bearer <JWT>` 서명 검증 (키 조회보다 먼저 → 실패는 항상 `403`). 서명된 `url`이 있어야 하고 그 URL의 `key` 파라미터가 요청 키와 **정확히** 같아야 한다. 브라우저용 설정 토큰은 쓸 수 없다 |
| OnlyOffice 서버 | `POST /api/v1/onlyoffice/callback?key=` | 본문 `token` 또는 `Authorization` JWT 서명 검증. 서명된 값만 사용, `key` 일치. 다운로드 URL 호스트는 `onlyoffice.allowed-download-hosts`에 있어야 한다 (비어 있으면 `onlyoffice.server-url`의 호스트만). 실패 시 `{"error": 1}` |

**JWT 규칙 (HS256, 비밀키 `onlyoffice.jwt-secret` = 문서 서버 `JWT_SECRET`)**

- 모든 토큰은 `exp`가 있어야 한다. `exp`가 없거나 지난 토큰은 거부한다. 문서 서버가 보내는 토큰에도 `exp`가 들어 있다.
- 백엔드가 서명하는 설정 토큰(`config.token`)은 `iat`·`exp`를 넣고 8시간 유효하다.
- 비밀키가 없거나 32바이트 미만이면 문서 서버 요청을 모두 거부한다 (fail-closed).

### GET /api/v1/onlyoffice/config 응답

```json
{
  "documentType": "cell",
  "document": { "fileType": "xlsx", "key": "3f9c0e…", "url": "http://host.docker.internal:8080/api/files/stream?key=<fileKey>", "title": "계약서 초안.xlsx" },
  "editorConfig": {
    "mode": "edit",
    "callbackUrl": "http://host.docker.internal:8080/api/v1/onlyoffice/callback?key=<fileKey>",
    "lang": "ko",
    "region": "ko-KR",
    "user": { "id": "kminj", "name": "김민준" },
    "customization": { "forcesave": true }
  },
  "token": "<JWT>"
}
```

| 필드 | 타입 | 설명 |
|------|------|------|
| `document.key` | string | **세션 키** (파일 키와 다름). 편집 세션은 저장으로 파일이 바뀌어도 유지되고 같은 파일을 연 사람끼리 공유하며, 최종 저장(2)·변경 없이 닫힘(4) 콜백 뒤 폐기된다. 읽기 전용 세션은 파일 상태(수정 시각·크기)에 묶여, NAS에서 파일이 바뀌면 다음에 열 때 새 키를 받는다 |
| `editorConfig.lang` / `region` | string | 편집기 언어 `ko`, 날짜·숫자 형식 `ko-KR` |
| `editorConfig.user` | object \| null | 편집기에 표시할 사용자 (`id` = 로그인 계정, `name` = 표시 이름) |
| `editorConfig.customization.forcesave` | boolean | `true`: 저장 버튼(Ctrl+S)을 누르면 즉시 NAS 파일에 저장 |
| `token` | string \| null | 위 설정 전체를 서명한 JWT. `DocEditor` 설정에 그대로 넘긴다. 서버에 비밀키가 없으면 null |

### POST /api/v1/onlyoffice/callback 처리 (status)

| status | 의미 | 처리 |
|------|------|------|
| 1 | 편집 중 | 없음 |
| 2 | 모두 닫음, 저장 준비 | 저장본을 받아 NAS에 쓰고 세션 종료 |
| 4 | 변경 없이 닫음 | 세션 종료 |
| 6 | 강제 저장 (저장 버튼) | 저장본을 받아 NAS에 쓰고 세션 유지 |
| 3, 7 | 저장 오류 | 경고 로그 |

- 저장본 다운로드가 실패하면(시간 초과·4xx·5xx) `{"error": 1}`을 돌려주고 세션은 유지한다.

- 서명된 `key`가 그 파일의 **현재 세션 키**여야 한다. 끝난 세션이나 다른 파일의 키는 `{"error": 1}`.
- 콜백마다 `fileKey`·`status`를 INFO 로그로 남긴다.
- 세션 키와 파일 키는 서버 메모리에 있다. 편집 중 백엔드가 재시작되면 그 세션의 저장은 거부된다 → 편집기를 닫고 목록에서 다시 연다.

### NAS 파일 응답의 경로

- `GET /api/v1/projects/{projectId}/folders/{folderId}/files` 항목과 `POST …/files`(신규 파일) 응답에 `path`(NAS 전체 경로)가 있다. 편집기 상단에 표시·복사용.

```json
{ "fileKey": "df2a0bcc-…", "path": "/tmp/nas-mock/erp/contract/계약서 초안.xlsx" }
```
