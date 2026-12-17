# 개발 인수인계: 현재 상태와 다음 할 일

- 작성: 2026-12-14 (다른 컴퓨터로 개발 환경을 옮기기 위해 정리), 갱신: 2026-12-17 (PR #37 법인카드 WA-b·WA-c1 머지, 0.8.0)
- 이 문서는 시점 기록이다. 기능·규칙의 기준은 `CLAUDE.md`, `docs/features.md`, `docs/design.md`, `docs/plans/`에 있다.

---

## 0. 새 컴퓨터에서 가장 먼저 할 것

### 0-1. 도구 설치 확인

| 도구 | 버전 | 확인 명령 |
|------|------|------|
| JDK | **21** (지금 PC: OpenJDK 21.0.7) | `java -version` |
| Docker Desktop | 29 이상 (Testcontainers 2.x는 Docker API 1.44 이상 필요) | `docker --version` |
| Node.js | **24 LTS** 권장 (vitest 5 지원: 22.12 이상의 22, 24, 26 이상. 25는 경고) | `node -v` |
| Git, GitHub CLI | gh는 PR 작업용 (없으면 PR은 웹에서 만든다) | `git --version`, `gh auth status` |
| Claude Code | | `claude --version` |

Maven은 설치하지 않는다 (`backend/mvnw` 사용). macOS Homebrew면 `brew install node@24 && brew link --force node@24`.

### 0-2. 받기와 첫 실행 (순서대로)

```bash
# 1) 받기 — main에 모든 작업이 있다 (§2)
git clone https://github.com/chjw956/ProjectManage.git   # SSH 키가 있으면 git@github.com:chjw956/ProjectManage.git
cd ProjectManage
git log --oneline -5                      # 최근 머지(PR #25 이후)가 보이면 된다

# 2) 로컬 전용 설정 (커밋되지 않는 파일, §4)
cd backend
printf 'ONLYOFFICE_JWT_SECRET=%s\n' "$(openssl rand -hex 32)" > .env
cp src/main/resources/application-local.yml.template src/main/resources/application-local.yml
#    → application-local.yml 의 onlyoffice.jwt-secret 을 .env 의 값과 똑같이 바꾼다
mkdir -p /tmp/nas-mock/erp/contract /tmp/nas-mock/erp/report /tmp/nas-mock/ai-rnd/kickoff
#    증적 챗봇 시연 파일까지: scripts/nas-mock-docqa.sh (Windows Git Bash는 NAS_MOCK_ROOT=C:/tmp/nas-mock)

# 3) DB·문서 서버
docker compose up -d                      # postgres(5432) + onlyoffice(8081)

# 4) 백엔드 (첫 실행 때 V1~V26 마이그레이션 + 가상 시드)
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
#    다른 터미널에서 확인:  curl -s localhost:8080/actuator/health   → {"status":"UP"}

# 5) 프론트엔드 (새 터미널)
cd ../frontend
npm ci
npm run dev                               # http://localhost:5173
```

### 0-3. 옮긴 환경이 맞는지 확인

```bash
cd backend && ./mvnw test                 # 725개 통과 (Docker 필요, 수 분)
cd ../frontend && npm test && npm run lint && npm run typecheck    # 242개 통과
```

화면 확인: 대시보드에 가상 사업들이 보이고, 사이드바 아래 사용자 "김민준"(kminj). 로그인 화면은 local 모드에서는 나오지 않는다 (§6-3).

---

## 1. 지금까지 만든 것

설계서 로드맵(`docs/design.md` §9) 기준:

| 단계 | 내용 | 상태 | 마이그레이션 |
|------|------|------|------|
| 1 협업 기반 | 역할 분리(SYS_ADMIN/PMO), 참여자, 내 업무, 알림, 감사 로그 기록 | 완료 | V6 |
| 2 업무 협업 | 업무 카드·칸반, 댓글·멘션·첨부, 이슈, 결정 로그, 타임라인, 주간 업데이트 | 완료 | V7~V9 |
| 3 비용 | 예산 집행 현황, 협약·비목 | 완료 | V10~V11 |
| 4 증적·일정 | 의무 일정·캘린더·마감 알림, 증빙 체크리스트·CSV | 완료 | V12~V13 |
| 5 관리자 콘솔 | 전체 사업·보관·감사 로그 조회, 사업 템플릿 | 완료 | V14~V15 |
| 6 사내 연동 | 6a 연동 API·온보딩 브리핑, 6b 메일·메신저 수신 설정(가짜 발송), 메일 SMTP 실제 발송 | 6a·6b·SMTP 완료(**사내 SMTP 정보·메신저는 IT 회신 대기**). 그룹웨어 SSO는 계획(`plans/slice-sso.md`) | V16, V19, V22 |
| 로그 보강 | 7a 요청 로그·거부 기록·감사 로그 보호, 7b 업무 기록·파일 추적 | 완료 | V17~V18 |
| 파일럿 D-1 | 사내 AD 로그인(LDAPS), 세션·CSRF·잠금·로그인 감사 | 완료 (가짜 AD로 검증, **실제 AD는 IT 회신 대기**) | V20 |
| 파일럿 D-2 | 운영 프로필, systemd·nginx·DB 계정 예시, 배포 묶음 스크립트, 운영 문서 | 완료 (로컬에서 prod 프로필 기동 확인, **실제 서버는 IT 회신 대기**) | — |
| e-HR 사람 단위 | 이메일 기준 한 사람, 본사·자회사 겸직 소속 (결정 E-14) | 완료 | V21 |
| 증적 챗봇 (N-5) | 본문 색인·본문 검색·규칙 응답·화면, LLM 없음 (`plans/slice-evidence-qa.md`) | 완료, **기본 꺼짐**. 켜기는 정보보안 회신(L-5) 뒤 `ops/deploy.md` §9 | V23 |
| 법인카드 WA-a·b·c1 | 카드 등록·사용 내역 수집, 거래 매칭·적요·잔액·집행 항목 연동, 그룹웨어 증적 기안(브라우저 호출), 가짜 WA (`plans/slice-wa.md`) | 완료, **기본 꺼짐**. 기안 결과 동기화(WA-c2)·실제 SAP 연결(WA-d)은 IT 회신(L-4) 뒤 | V24~V26 |

- 테스트: 백엔드 725개, 프론트 242개. lint(oxlint)·typecheck 통과.
- 버전: **0.8.0** (`CHANGELOG.md`). 태그 `v0.8.0`은 머지 뒤 붙인다.
- 화면·권한 전체: `docs/features.md`. API: `docs/api.md`.

## 2. Git·PR 상태

**`main`이 최신이다 (2026-12-17, V26까지).** PR #37(법인카드 WA-b·WA-c1)까지 머지했다. `docs/sso-plan`(그룹웨어 SSO 계획)은 별도 PR.

- 경위: #11~#19를 위로 쌓아(stack) 만들면서 `main`이 아니라 바로 아래 브랜치로 머지했다. #20의 base를 `main`으로 바꿔(`main`에만 있던 PR #9 문서와의 충돌은 해결) #11~#20을 한 번에 넣고, #21(테스트 의존성)·#22(IT 요청서·인수인계 문서)를 머지했다.
- 옛 기능 브랜치(`feat/*`, `docs/*`, `chore/*`)는 모두 `main`에 들어 있다. 새 작업에 쓰지 않는다.
- 앞으로는 PR을 쌓지 말고 **`main`에서 브랜치 → PR → 머지**를 한 단계씩 한다.

```bash
git checkout main && git pull
git checkout -b feat/<작업 이름>          # 새 작업
```

## 3. 다음 할 일

### 3-1. 사용자가 할 것 (개발 외)

| # | 할 일 | 문서 |
|------|------|------|
| U-1 | **IT·정보보안 요청서 발송** — 요청 부서·담당, 회신 희망일 칸 채우기 | `docs/ops/it-request.md` |
| U-2 | 파일럿 대상 사업 3~5개(정부사업 1개 이상, 기밀 제외), 파일럿 담당·PMO·시스템 관리자(첫 SYS_ADMIN)·재무·중간 투입자 테스트 2명 정하기 | `docs/plans/pilot-prep.md` §2·§3 |
| U-3 | 개발 PC Node 24 LTS | §0-1 |

### 3-2. 개발 — IT 회신 없이 바로 할 수 있는 것

| # | 할 일 | 비고 |
|------|------|------|
| ~~N-1~~ | `docs/plans/pilot-prep.md` 상태 갱신 | **완료 (2026-12-16)**: §4 로그인·배포 구현됨, IT 회신 대기 |
| ~~N-2~~ | 파일럿 지표 SQL (pilot-prep D-4) | **완료 (2026-12-16)**: `docs/plans/pilot-metrics.sql`, 조회 전용 계정 예시 `deploy/db/roles.sql.example` |
| ~~N-3~~ | 역할별 1장 안내서 (pilot-prep D-5) | **완료 (2026-12-16)**: `docs/guide/` (README·pm·member·lead-pmo). 문의처 칸은 U-2 뒤 채운다 |
| ~~N-4~~ | `CHANGELOG.md` 갱신 | **완료 (2026-12-16)**: 0.6.0 (V6~V22), pom·package.json 버전 0.6.0 |
| ~~N-5~~ | 증적 챗봇 Q-a·Q-b | **완료 (2026-12-16)**: `docs/plans/slice-evidence-qa.md`, V23, 기본 꺼짐 |
| ~~N-6~~ | 챗봇 운영 준비·0.7.0 정리 | **완료 (2026-12-16)**: 환경 변수·켜는 순서(`ops/deploy.md` §9)·백업에서 색인 제외(X-1)·새벽 색인 04:00(X-2)·시연 파일 스크립트(X-3) |
| N-7 | WA 법인카드 연동 | **WA-a·b·c1 완료 (2026-12-17)**: 설계 `plans/slice-wa.md`(C-1~C-34). 남은 WA-c2(기안 결과·실제 양식)·WA-d(실제 SAP 연결)는 IT 회신(L-4) 뒤. 가정대로 WA-d를 먼저 만들 수는 있다 |
| ~~N-8~~ | 0.8.0 정리 | **완료 (2026-12-17)**: CHANGELOG·버전·운영 문서 |

### 3-3. IT 회신 뒤

1. 개발 서버 설치 (`docs/ops/deploy.md` §2): 실제 AD 로그인 확인(`AUTH_LDAP_MATCH` 결정), e-HR dry-run → 첫 동기화 → 첫 SYS_ADMIN 지정.
2. 파일럿 1주 전 리허설: 가상 사업으로 전 기능, 백업·복구 리허설, 30분 시연.
3. 파일럿 6주 운영: 주 1회 배포, 피드백(버그 즉시 / 불편 다음 배포 / 기능 요청 파일럿 뒤).
4. 게이트(주간 업데이트 작성률 80%, 사업당 결정·이슈 3건) 통과 뒤: 메일 발송 켜기·메신저 연결, 그룹웨어 SSO(`plans/slice-sso.md`, 암호화 세부 회신 뒤), 법인카드·그룹웨어 연동.

## 4. 커밋되지 않는 로컬 파일

새 컴퓨터에서 **새로 만든다** (§0-2). 옛 PC 값을 옮길 필요는 없다(로컬 전용 가짜 값). 옮기더라도 메일·메신저·저장소에 올리지 않는다.

| 파일 | 내용 | 만드는 법 |
|------|------|------|
| `backend/.env` | `ONLYOFFICE_JWT_SECRET` (문서 서버 컨테이너용) | `openssl rand -hex 32` |
| `backend/src/main/resources/application-local.yml` | 로컬 DB 접속, 시드, NAS 루트(`/tmp/nas-mock`), OnlyOffice 비밀키(위와 같은 값), 가짜 e-HR | 템플릿 복사 |
| `frontend/.env.local` | 선택. `VITE_ONLYOFFICE_URL` (기본 `http://localhost:8081`) | 기본값이면 필요 없음 |
| `/tmp/nas-mock/…` | 시드 사업의 증적 폴더 (빈 폴더로 시작) | `mkdir -p` |

- 로컬 DB 데이터는 옮기지 않는다. 시드(`R__seed_local.sql`)가 같은 가상 데이터를 다시 만든다. 옛 PC에서 시험하며 만든 데이터(예: "가상 기록 확인 사업")는 없어도 된다.

## 5. Claude Code로 이어서 작업할 때

- 프로젝트 규칙(`CLAUDE.md` 3개)과 스킬(`.claude/skills/`: feature-slice, history-logging, calc-rules, db-migration)은 저장소에 있어 그대로 따라온다.
- **옛 PC의 Claude 메모리는 따라오지 않는다.** 새 세션에서 처음에 알려 줄 것:
  - 설명·보고·질문은 한국어로
  - 이 문서(`docs/HANDOFF.md`)를 먼저 읽고 이어서 진행
- 지금까지의 작업 방식:
  - 3개 파일 이상 바꾸는 작업은 계획(`docs/plans/`)을 먼저 정리하고 확인받은 뒤 구현
  - 결정은 ID(예: PD-1)와 추천안으로 정리 → 확인 → 구현
  - 새 의존성은 추가 전에 확인
  - 완료 = 테스트 + lint/typecheck + 관련 문서(api.md, features.md, design.md, CLAUDE.md) 갱신
  - 커밋은 Conventional Commits(본문 한국어). push는 사용자가 하고(`! git push -u origin <브랜치>`), Claude가 `gh pr create`

## 6. 알아 두면 좋은 것

### 6-1. 실행 관련
- Spring Boot는 compose 서비스가 **하나라도** 떠 있으면 나머지를 띄우지 않는다. `docker compose up -d`로 전부 띄우고 백엔드를 실행한다.
- 백엔드 명령은 `backend/`에서 (`mvnw`는 루트에 없다). 빌드에서 테스트를 건너뛰지 않는다(`-DskipTests` 금지).
- API 타입 재생성: 백엔드 실행 중에 `cd frontend && npm run gen:api`.
- 시드 파일이 바뀌면 로컬 DB 데이터가 초기화된다.

### 6-2. 사용자 시점 바꾸기 (local 프로필)
`X-Dev-User` 헤더로 시드 사용자를 바꾼다: kminj(PM), parkth, choisj(팀장), jungha, hanyr, lseoy, yoonsj(PMO), kangdy(SYS_ADMIN). 자세히: `docs/features.md` §9.

### 6-3. 로그인 화면 보기
local 프로필은 로그인 없이 쓰는 개발 모드다. 로그인 화면은 가짜 로그인으로 띄운다(local 백엔드를 끄고):

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.arguments="--auth.mode=fake --auth.fake-users.kminj=test1234 --auth.fake-users.yoonsj=test1234 --auth.fake-users.kangdy=test1234 --spring.flyway.locations=classpath:db/migration,classpath:db/seed"
```

kminj = PM, yoonsj = PMO, kangdy = SYS_ADMIN(관리자 콘솔 감사 로그에서 `LOGIN` 확인). 비밀번호는 명령에 적은 값(가짜 모드 전용).

### 6-4. 배포 묶음
`scripts/build-release.sh` (커밋된 상태에서, Docker 필요) → `release/projtrack-<버전>-<커밋>.tar.gz`. 서버 설치·배포·롤백은 `docs/ops/deploy.md`.

### 6-5. 관련 문서 지도

| 무엇 | 어디 |
|------|------|
| 구현된 기능·권한표 | `docs/features.md` |
| 설계·로드맵·결정 | `docs/design.md`, `docs/plans/roadmap-collab*.md` |
| 기능별 계획·결정 | `docs/plans/slice-*.md` |
| 로그 3층 원칙 | `docs/plans/logging-review.md` |
| 파일럿 계획 | `docs/plans/pilot-prep.md`, `docs/plans/pilot-auth-deploy.md` |
| 운영 설치·배포 | `docs/ops/deploy.md`, `deploy/` |
| IT 요청서 | `docs/ops/it-request.md` |
