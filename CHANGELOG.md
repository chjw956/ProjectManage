# 변경 이력 (CHANGELOG)

이 파일은 ProjTrack의 주요 변경사항을 기록한다.
형식은 [Keep a Changelog](https://keepachangelog.com/ko/1.1.0/)를 따르고,
버전은 [유의적 버전(SemVer)](https://semver.org/lang/ko/)을 따른다.

- 작업 중인 변경은 `Unreleased`에 적고, 릴리스할 때 버전 번호와 날짜를 붙여 옮긴다.
- 분류: `추가`(새 기능) · `변경`(기존 동작 변경) · `수정`(버그 수정) · `제거` · `보안`
- DB 마이그레이션이 포함되면 버전(V*) 번호를 함께 적는다.

## [Unreleased]

로드맵 1단계 "협업 기반"(관리자 역할 분리, 기밀 열람 권한, 감사 로그, 참여자 관리, 내 업무, 알림 화면)과 2단계 2a "업무 카드·칸반·댓글". (설계: `docs/plans/slice-collab-base.md`, `docs/plans/slice-collab-work.md`, 결정: `docs/plans/roadmap-collab-review.md`)

### 추가
- **알림 메일 실제 발송** (`docs/plans/slice-notify.md` §K): 메일 채널 `smtp` 모드(사내 SMTP, UTF-8 텍스트, STARTTLS 기본 켬, 시간 제한 10초), 커밋 뒤 발송을 별도 스레드로, 받는 사람 허용 목록(`notify.mail.allowed-recipients`, local은 필수), 관리자 콘솔 "테스트 메일"(`POST /api/v1/admin/notification-channels/MAIL/test`, SYS_ADMIN). 의존성 `spring-boot-starter-mail`. 알 수 없는 채널 모드는 이제 시작을 거부한다
- **DB 마이그레이션 V22** (`V22__notify_test_audit.sql`): 감사 로그 action `NOTIFY_TEST`
- **본사·자회사 겸직 = 한 사람** (결정 E-14, `docs/decisions/E-14-email-identity.md`): e-HR 동기화가 같은 이메일의 행을 한 사용자로 묶고 사번마다 소속(본사 `HQ`·자회사 `SUB`)을 둔다. 재직상태는 소속 하나라도 재직이면 재직, 소관 팀장은 재직 중인 소속 전체로 판정. `/me`·참여자·사용자 검색·관리자 사용자 응답에 `affiliations`, 화면은 겸직이면 "본사 · 부서 / 자회사 · 부서". 이메일 없는 사람과 시스템·테스트 계정은 가져오지 않는다. 사용자 검색에 이메일 추가
- **DB 마이그레이션 V21** (`V21__user_affiliation.sql`): `app_user_affiliation`(기존 사번·부서를 옮김), `app_user` 이메일 유일 인덱스(소문자, 빈 값 제외)
- **칸반 보드** `/projects/{id}/board` (2a): 예정·진행중·검토·완료 열, 드래그·"상태 바꾸기"로 이동, 되돌림 사유 창, 담당·마감·우선순위·공정 필터(URL), 완료는 최근 14일. API `GET /api/v1/projects/{id}/board`
- **업무 카드** (2a): 상태 `REVIEW`(검토) 추가, 우선순위(`priority`), 카드 상세(관찰·첨부·댓글), WBS Task 상세에도 같은 댓글·첨부
- **공통 댓글·멘션·관찰자·첨부** (2a): Task·이슈·결정 대상. 조회 권한이면 댓글, `@계정` 멘션 알림(볼 수 없는 사람은 알리지 않고 작성자에게 안내), 삭제 흔적, 관찰자 새 댓글 알림, NAS(사업 폴더 아래)·URL 링크 첨부. 알림 유형 `MENTIONED`, `COMMENT_ADDED`
- 내 업무에 **나를 멘션한 글**(최근 14일) 구역
- **DB 마이그레이션 V7** (`V7__collab_work_cards.sql`): Task 상태 REVIEW·우선순위, 저장 상태 DELAYED 제거, 타임라인 중요도 정리, `comment`·`comment_mention`·`watcher`, 문서 링크 확장
- **관리자 역할 분리**: `SYS_ADMIN`(사용자·역할·e-HR만, 사업 내용 안 봄), `PMO`(사내·정부 사업 전체 조회 + 참여자·PM 관리, 업무 내용 쓰기 없음)
  - 역할 지정 API `GET /api/v1/admin/users`, `PUT /api/v1/admin/users/{userId}/roles` (SYS_ADMIN, 사유 필수)
- **기밀 열람 권한**: PMO 요청 → 사업 PM 승인 → 최대 30일 조회만. `…/access-grants` 요청·승인·거절·회수 API, 대시보드 기밀 카드 "열람 요청", 참여자 화면 승인 패널
- **감사 로그** (`audit_log`): PMO의 비참여 사업 조회·관리, 열람 권한 조회, 열람 요청·처리, 역할 변경. 조회는 같은 사업 10분에 1건
- **참여자 관리** 화면 `/projects/{id}/members`와 API: 사용자 검색(활성 PM·PMO), 추가(사유 선택), 역할 변경·이탈(사유 필수), 마지막 PM 보호
- **Task 담당자를 사용자로 지정** (`assigneeUserId`): WBS 정보 수정에서 참여자 선택, 배정 알림
- **내 업무** 화면 `/my`와 API `GET /api/v1/me/work`: 배정 업무, 7일 내 마감·지연, 내가 PM인 사업의 위험 신호
- **알림 화면**: 사이드바 알림 배지(60초 갱신)·목록·모두 읽음 (`PATCH /api/v1/notifications/read-all`). 알림 유형 추가: 참여·배정·열람 요청·열람 결과
- 사이드바에 로그인 사용자 이름·부서·역할 표시 (고정값이던 "김민준" 제거)
- **DB 마이그레이션 V6** (`V6__collab_base.sql`): 역할 이전(ADMIN→SYS_ADMIN, GOV_MANAGER→PMO), `project_access_grant`, `audit_log`, `task.assignee_user_id`, 알림 유형 확장
- 로컬 시드: PMO(`yoonsj`)·시스템 관리자(`kangdy`) 가상 계정, 업무 담당자 연결, 만료된 열람 권한 이력

### 변경
- `GOV_MANAGER` 역할을 `PMO`로 통합, `ADMIN`은 `SYS_ADMIN`으로 바꾸고 사업 조회 범위를 없앰 (결정 D-1, D-4)
- 관리 권한(`checkManage`)을 활성 PM 또는 PMO(기밀 제외)로 확대
- 예산 금액 열람 대상에 PMO 추가 (기밀은 열람 권한이 있을 때만)
- e-HR 알림의 마지막 수신자를 관리자 → PMO로
- Task 담당자 **첫 배정은 사유 없이** 저장 (변경·해제는 사유 필수, 결정 D-5)
- **업무 상태 변경**: 정방향(예정→진행중→검토→완료)은 사유 없이, 되돌림만 사유 필수 (결정 D-5). 완료를 되돌리면 실제 종료일을 비움
- **지연은 저장 상태가 아님**: 기존 `DELAYED` 업무는 진행중으로 옮기고 지연은 계산만 (`DELAYED`로 저장하면 400)
- **타임라인 중요도**: 0 잦은 진행(카드 정방향 이동) / 1 일반 변경(기본) / 2 주요 사건. 사업 홈 최근 동향은 1 이상만, 미갱신 판정은 모든 활동 기준

## [0.5.0] - 2026-12-01

사업 단위 권한 검사와 e-HR 연동, 파일 접근 보안, OnlyOffice 저장·편집 개선. (PR #1, 설계: `docs/plans/slice-auth-ehr.md`)

> **업그레이드 시 필요한 작업**
> - DB 마이그레이션 V4·V5가 적용된다.
> - OnlyOffice JWT 비밀키를 `backend/.env`(`ONLYOFFICE_JWT_SECRET`)와 `application-local.yml`(`onlyoffice.jwt-secret`)에 같은 값(32자 이상)으로 넣는다. 비어 있으면 문서 서버 요청을 모두 거부한다.
> - OnlyOffice 컨테이너를 다시 만든다 (`docker compose up -d --force-recreate onlyoffice`).
> - `GET /api/v1/projects` 응답 형식이 바뀌었다 (`masked`, nullable 필드). 프론트는 `npm run gen:api`로 갱신되어 있다.

### 추가
- **사업 단위 권한 검사**: `ProjectAccessChecker`를 실제 검사로 교체 (판정 규칙은 순수 함수 `AccessPolicy`)
  - 기준은 `project_member` 활성 참여(투입일 ≤ 오늘 < 이탈일). 휴직·퇴사자는 모든 사업 거부
  - 소관 팀장·정부사업 관리자(정부사업)·시스템 관리자는 조회만
  - 기밀 사업: 참여자는 전체, 소관 팀장·관리자는 목록에 이름·상태만, 그 외에는 목록에도 노출하지 않음. 대외비는 일반과 같은 규칙
  - 예산 금액 마스킹 헬퍼 `BudgetAmountMasker` (PM·승인권자·재무·정부사업 관리자만 금액, 그 외 집행률만)
- **e-HR 연동**: `EhrClient` 인터페이스와 가짜 구현(`FakeEhrClient`), 매일 02:00 동기화
  - 퇴사·휴직 → 모든 참여 회수 + 타임라인 `MEMBER_CHANGED`(AUTO), 부서 이동 → PM 알림, 복직 → 자동 복구 안 함
  - 안전장치(빈 목록·급감·대량 회수 시 중단), 요청 중 e-HR 호출 없음(장애 시에도 동작)
  - 관리자 API `POST /api/v1/admin/ehr-sync`, `GET /api/v1/admin/ehr-sync/runs`
- 현재 사용자 `GET /api/v1/me`, 앱 내 알림 `GET /api/v1/notifications`, `PATCH /api/v1/notifications/{id}/read`
- local 프로필 전용 `X-Dev-User` 헤더로 사용자 전환. 시드에 권한 확인용 가상 사용자 6명과 가상 기밀 사업 추가
- 대시보드 기밀 사업 카드 (이름·상태만 표시)
- OnlyOffice 편집기 한국어(`ko`, `ko-KR`)와 사용자 이름 표시
- 파일 뷰어 상단에 NAS 경로와 "경로 복사" 버튼. 파일 목록·신규 파일 응답에 `path` 추가
- **DB 마이그레이션**
  - V4 (`V4__auth_ehr.sql`): `app_user` e-HR 필드, `project.owner_dept_code`, `dept`, `app_user_role`, `ehr_sync_run`, `ehr_change_log`, `notification`
  - V5 (`V5__ehr_sync_single_running.sql`): 동기화 실행 중(RUNNING) 1건만 허용
- 문서: 기능 안내 `docs/features.md`, `README.md`

### 변경
- `GET /api/v1/projects`: 볼 수 있는 사업만 반환. `masked` 추가, 마스킹 행은 `progress`·`openIssueCount` 등이 `null`
- 사업 등록자가 자동으로 PM이 되고, 주관 부서 = 등록자 부서. 재직 중이 아니면 403
- **파일 뷰어**: 목록의 보기·편집 버튼을 없애고 파일 이름을 누르면 읽기 전용으로 열기, 상단 "편집하기"로 편집 전환. 편집 권한이 없으면 읽기 전용 유지 + 안내
- OnlyOffice `document.key`를 파일 키 대신 세션 키로 사용 (편집 세션은 닫힐 때까지 유지, 읽기 세션은 파일 상태에 묶임)
- OnlyOffice 강제 저장 켜기: 저장 버튼(Ctrl+S)을 누르면 즉시 NAS 파일에 저장
- `compose.yaml`: OnlyOffice `JWT_ENABLED=true`, `JWT_SECRET=${ONLYOFFICE_JWT_SECRET}` (값은 `backend/.env`)

### 수정
- 권한 거부가 500으로 응답하던 문제 → 403 ProblemDetail
- 웹에서 편집한 내용이 저장 버튼으로 저장되지 않고, 다시 열면 저장 전 캐시가 뜰 수 있던 문제
- 저장본 다운로드 실패 시 콜백이 500으로 응답하던 문제 → `{"error": 1}`

### 보안
- `/api/files/stream`, `/api/v1/onlyoffice/config`가 파일 키만으로 접근되던 문제 → 사업 권한 검사 (편집 모드는 쓰기 권한)
- 서명 없는 저장 콜백으로 NAS 파일을 덮어쓸 수 있던 문제 → JWT(HS256) 서명 검증, 서명된 값만 사용, 다운로드 호스트 제한
- 문서 서버 토큰: 만료(`exp`) 필수, 다운로드 토큰은 URL의 파일 키가 요청 키와 정확히 일치해야 함 (설정 토큰 재사용 차단)
- 비밀키가 없으면 문서 서버 요청을 모두 거부 (fail-closed)

## [0.4.2] - 2026-11-22

NAS 파일(xlsx·docx 등)이 OnlyOffice에서 열리지 않던 문제 수정.

### 수정
- **NAS 파일(xlsx·docx 등)이 웹에서 열리지 않고 "파일을 불러오는 중..."에 멈추던 문제**
  - OnlyOffice API 스크립트 로드 경쟁 조건: 개발 모드(StrictMode)의 effect 2회 실행 시 두 번째 실행이 로드 완료 전에 통과해 에디터를 만들지 않았음 → 공용 로더(`pages/NasFiles/docsApi.ts`)로 로드 완료까지 대기
  - OnlyOffice 7.x+가 사설 IP(host.docker.internal)에서 문서 다운로드를 차단해 "Download failed (-4)" 발생 → `compose.yaml`에 `ALLOW_PRIVATE_IP_ADDRESS=true` 추가
  - 오류가 나도 로딩 표시만 남던 문제 → OnlyOffice `onError`·스크립트 로드 실패를 화면에 표시, 창을 닫으면 에디터 정리

## [0.4.1] - 2026-11-22

WBS·간트 화면 맞춤 보기, 가로 스크롤 시 사이드바·왼쪽 표 겹침 수정.

### 변경
- **WBS·간트 기본 보기를 "기간 축소"(화면 맞춤)로 변경**: 가로 스크롤 없이 전체 기간을 한 화면에 표시, 눈금은 월 라벨만
- "주 단위" 보기의 1주 열 너비 80px → 44px

### 수정
- **간트를 가로 스크롤하면 페이지 전체가 밀려 공정/Task 항목이 왼쪽 메뉴(사이드바) 위로 드러나던 문제**: 본문 영역이 콘텐츠 폭만큼 늘어나던 레이아웃(`min-w-0` 누락)을 고쳐 간트 영역 안에서만 스크롤. 사이드바를 항상 위에 표시
- 가로 스크롤 시 간트 막대·오늘선이 간트 왼쪽 고정 표(공정/Task 칸) 위로 그려지던 문제
- 기간 축소 보기에서 첫 월 라벨이 다음 월 라벨과 겹치고 구분선이 라벨을 가로지르던 문제
- 숨겨진 "+ 작업" 버튼이 자리를 차지해 공정 이름이 일찍 잘리던 문제
- 날짜 눈금 헤더가 가로 스크롤을 따라가지 않아 막대와 날짜가 어긋나던 문제
- "기간 축소" 보기에서 막대가 1주=80px 기준으로 그려져 눈금과 어긋나고 오늘선이 표시되지 않던 문제
- 눈금 시작(다음 월요일)과 막대 기준일이 달라 최대 6일 어긋나던 문제 → 막대·눈금·오늘선을 같은 기준(첫 주 월요일, %)으로 계산
- 날짜를 UTC로 변환해 한국 시간에서 하루 밀리던 문제 (오늘선·진행 중 막대)

### 제거
- 사용하지 않던 `features/gantt/GanttTimeline.tsx`, `GanttLeftTable.tsx`

## [0.4.0] - 2026-11-22

WBS·간트 화면에서 공정·Task·마일스톤 일정 관리, 담당자 변경 사유 필수화.

### 추가
- **WBS·간트 화면에서 일정 관리**
  - 공정 추가(헤더 "+ 공정", 공정이 없을 때 "첫 공정 추가하기"), 세부 Task 추가(공정 행 "+ 작업")
  - 공정·Task 상세 창에 "정보 수정"(이름·부서·담당자)·"삭제" 추가. 삭제는 사유 필수, 공정 삭제 시 하위 Task 수 경고
  - "마일스톤 관리" 창: 마일스톤 추가·수정(계획일 변경 시 사유 필수, 변경 전→후 표시)·삭제(사유 필수)
  - 일정 변경 창에 변경 전 → 후 표시, 서버 오류 메시지 표시
- 공용 모달 컴포넌트 `components/Modal`, 오류 메시지 유틸 `lib/api-error`

### 변경
- **Task 담당자 변경은 사유 필수**: `PUT /api/v1/projects/{projectId}/tasks/{taskId}`에 `reason` 추가. 담당자가 실제로 바뀌면 사유가 없을 때 400, 바뀌면 타임라인 `MEMBER_CHANGED` 기록 (이름·부서는 사유 불필요)
- 공정·Task 생성과 계획 일정 변경에서 종료일이 시작일보다 앞서면 400
- 마일스톤을 계획일 없이 생성하면 DB 오류(500) 대신 400
- OnlyOffice 콜백 API에 `operationId=onlyOfficeCallback` 지정 → `npm run gen:api` 전체 재생성 가능 (`useCallback` 이름 충돌 해소)

### 수정
- 일정 변경·추가·수정·삭제 후 간트·마일스톤·사업 홈·대시보드가 다시 불러와지지 않던 문제
- 검색 필터 중 공정 상세의 "세부 Task N건"이 필터된 수로 표시되던 문제

## [0.3.0] - 2026-11-22

증적자료 폴더 등록, 열린 이슈 모달, WBS·간트 상세 보기.

### 추가
- **사업 등록 시 증적자료 폴더 등록 (선택)**: 새 프로젝트 등록 모달에 폴더 이름·NAS 경로 입력란 추가
  - `POST /api/v1/projects`에 `evidenceFolderLabel`, `evidenceFolderPath` 필드 추가. 경로가 있으면 폴더 이름 필수
  - 사업과 폴더를 같은 트랜잭션으로 등록하고, 폴더 등록이 실패하면 사업 등록도 롤백
  - 등록 실패 시 서버 오류 메시지를 모달에 표시
- **열린 이슈 모달**: 대시보드 카드의 "열린 이슈 N건"과 사업 홈의 "열린 이슈" 카드를 누르면 이슈 목록 모달 표시
  - 이슈 조회 API `GET /api/v1/projects/{projectId}/issues?status=open` (CLOSED 제외, 조회 전용)
  - 정렬: 등급(상→중→하) → 목표일 빠른 순(미정은 뒤) → 발생일 순
  - 목표일 경과 여부(`overdue`)를 서버에서 계산해 "기한 초과"로 표시
  - 이슈 0건이면 버튼 비활성화
  - 공용 컴포넌트 `features/issue-register/OpenIssuesModal`
- **WBS·간트 공정/Task 상세 보기**: 왼쪽 표의 공정·Task 이름을 누르면 상세 창 표시 (`features/gantt/WbsItemDetailModal`)
  - Task: 소속 공정, 상태(지연 포함), 진행률, 담당 부서·담당자, 계획·실제 기간. "일정 변경" 버튼으로 일정 변경 창 전환
  - 공정: 상태, 진행률, 담당자, 계획 기간, 세부 Task 수, 공사 여부, 금액
  - 간트 막대 클릭은 기존과 같이 일정 변경 창을 연다

### 변경
- NAS 경로가 허용 루트 밖일 때 응답을 `403 Forbidden` → `400 Bad Request`로 변경 (`InvalidNasPathException`). 폴더 등록·수정·파일 조회 API 모두 해당

## [0.2.0] - 2026-11-22

사업 등록, NAS·OnlyOffice 연동, frontend 초기 구성.

### 추가
- **사업 등록 API**: `POST /api/v1/projects` — 사업명·유형(INTERNAL/GOV)·단계·기간·한 줄 요약으로 신규 사업 생성 (`CreateProjectRequest`)
- **NAS 폴더 연동**
  - 사업별 NAS 폴더 등록·조회·수정·삭제: `/api/v1/projects/{projectId}/folders`
  - 폴더 내 파일 목록 조회·새 파일 생성: `/api/v1/projects/{projectId}/folders/{folderId}/files`
  - 파일 스트리밍: `GET /api/files/stream`
  - 접근 허용 루트 설정 `nas.allowed-roots` (기본 `/mnt/nas`)
  - 새 문서용 빈 템플릿 `templates/blank.docx`, `templates/blank.xlsx`
- **OnlyOffice 문서 편집 연동**
  - 에디터 설정 조회 `GET /api/v1/onlyoffice/config`, 저장 콜백 `POST /api/v1/onlyoffice/callback`
  - `backend/compose.yaml`에 `onlyoffice/documentserver:8.2` 서비스 추가 (포트 8081)
  - 설정 `onlyoffice.server-url`, `onlyoffice.callback-host`
- **DB 마이그레이션 V3** (`V3__add_project_folder.sql`): `project_folder` 테이블 추가
- **frontend 초기 구성**: React 19 + TypeScript + Vite, TanStack Query/Table, React Router, orval API 타입 생성
  - 화면: 대시보드, 사업 홈, WBS·간트, NAS 파일
  - 공통 컴포넌트: `Badge`, `EmptyState`, `StatusLight`
  - MSW 기반 테스트 핸들러·픽스처
- **문서**: `docs/api.md`에 프로젝트·마일스톤 API 계약 작성

### 변경
- 로컬 시드(`R__seed_local.sql`)를 2026-11-21 기준으로 재구성: 사용자 3명, 가상 사업 2건(ERP·AI R&D)의 마일스톤, 공정 5개, 세부 Task 12개

## [0.1.0] - 2026-11-21

1단계 공통 기반과 WBS·마일스톤·프로젝트 슬라이스. (`e260d03`)

### 추가
- **DB 마이그레이션**
  - V1 (`V1__create_schema.sql`): 전체 스키마 생성
  - V2 (`V2__extend_timeline_event.sql`): timeline_event 확장
  - R (`R__seed_local.sql`): 로컬 시드
- **WBS(공정·Task) API**: 생성·수정·삭제, 순서 변경, 일정·실제일·상태·진행률 변경
  - 일정 변경은 사유 필수 + 타임라인 `SCHEDULE_CHANGED` 이벤트 자동 기록
- **마일스톤 API**: 목록·생성·수정(날짜 변경 시 이벤트 기록)
- **간트 API**: 계획 대비 실제 일정 조회
- **프로젝트 API**: 사업 목록(포트폴리오 대시보드), 사업 홈 요약
- **계산 로직**: `TaskCalculator`(진척률·지연 판정), `ProjectStatusCalculator`(상태 신호) — 순수 함수 + 단위 테스트
- **테스트**: `@WebMvcTest` 컨트롤러 테스트, `@DataJpaTest` 리포지토리 테스트, Testcontainers 설정
- **API 문서**: springdoc-openapi Swagger UI (`/swagger-ui.html`)
- **문서**: 설계서 `docs/design.md`, 슬라이스 계획 `docs/plans/slice-01-project-wbs.md`, 화면 참고 이미지 `docs/screens/`

[Unreleased]: https://github.com/chjw956/ProjectManage/compare/v0.5.0...HEAD
[0.5.0]: https://github.com/chjw956/ProjectManage/compare/v0.4.2...v0.5.0
[0.4.2]: https://github.com/chjw956/ProjectManage/compare/v0.4.1...v0.4.2
[0.4.1]: https://github.com/chjw956/ProjectManage/compare/v0.4.0...v0.4.1
[0.4.0]: https://github.com/chjw956/ProjectManage/compare/v0.3.0...v0.4.0
[0.3.0]: https://github.com/chjw956/ProjectManage/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/chjw956/ProjectManage/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/chjw956/ProjectManage/releases/tag/v0.1.0
