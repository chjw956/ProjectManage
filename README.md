# ProjTrack — 프로젝트·정부사업 트래킹 플랫폼

사내 프로젝트와 정부사업의 진행 상황, 의사결정, 일정(WBS), 문서를 한곳에 기록하는 사내망 전용 웹 서비스다.

- **중간에 투입된 사람**도 사업 홈과 타임라인만 보고 히스토리를 빠르게 파악할 수 있게 한다.
- **전체 사업 현황**을 한 화면(포트폴리오 대시보드)에서 본다.
- 일정·담당자를 바꾸면 **사유를 받아 타임라인에 자동으로 남긴다**.
- 문서는 NAS 원본을 그대로 쓰고 OnlyOffice로 읽고 편집한다.

지금 쓸 수 있는 기능은 **[docs/features.md](docs/features.md)** 에 정리되어 있다.

## 문서

| 문서 | 내용 |
| --- | --- |
| [docs/HANDOFF.md](docs/HANDOFF.md) | **개발 인수인계** — 현재 상태, PR 정리, 다음 할 일, 새 컴퓨터 첫 실행 명령 |
| [docs/features.md](docs/features.md) | 구현된 기능 안내 (화면별 기능, 권한, e-HR, 로컬 테스트 계정) |
| [docs/design.md](docs/design.md) | 전체 설계서 (목표, 기능 설계, 데이터 모델, 권한·보안, 로드맵) |
| [docs/api.md](docs/api.md) | API 계약 |
| [docs/plans/](docs/plans/) | 슬라이스별 구현 계획·결정·결과 |
| [CHANGELOG.md](CHANGELOG.md) | 버전별 변경 이력 |
| [CLAUDE.md](CLAUDE.md), [backend/CLAUDE.md](backend/CLAUDE.md), [frontend/CLAUDE.md](frontend/CLAUDE.md) | 개발 규칙 (아키텍처, 보안 제약, 코딩·테스트 규칙) |

## 구성

```
backend/    Spring Boot 4 API (Java 21, Maven), PostgreSQL, Flyway
frontend/   React + TypeScript + Vite, TanStack Query, orval(API 타입 생성)
docs/       설계서, API 문서, 기능 안내, 화면 참고 이미지(reference_screens/), 실행 화면 캡처(screenshots/), 슬라이스 계획(plans/)
backend/compose.yaml   postgres(5432), OnlyOffice 문서 서버(8081)
```

## 로컬 실행

필요한 것: Java 21, Node.js, Docker

### 1. 설정 파일 (처음 한 번, 커밋하지 않음)

```bash
# OnlyOffice JWT 비밀키 (32자 이상): 문서 서버 컨테이너가 읽는다
cd backend
printf 'ONLYOFFICE_JWT_SECRET=%s\n' "$(openssl rand -hex 32)" > .env

# 백엔드 로컬 설정: 템플릿을 복사한 뒤 jwt-secret에 위 .env와 같은 값을 넣는다
cp src/main/resources/application-local.yml.template src/main/resources/application-local.yml
```

- `.env`와 `application-local.yml`의 비밀키가 다르면 문서 편집기가 서명 오류로 열리지 않는다.
- 비밀키가 비어 있으면 문서 서버 요청을 모두 거부한다(fail-closed).

### 2. DB·문서 서버

```bash
cd backend
docker compose up -d        # postgres + onlyoffice
```

> Spring Boot는 compose 서비스가 **하나라도** 떠 있으면 나머지를 띄우지 않는다. OnlyOffice만 떠 있으면 postgres가 안 떠서 `localhost:5432 연결 거부`가 난다. 위처럼 전부 띄우거나, 아무것도 띄우지 않은 상태에서 백엔드를 실행한다.

### 3. 백엔드

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

- 실행 위치는 `backend/`다. 루트에는 `mvnw`가 없다.
- 시작할 때 Flyway 마이그레이션과 로컬 가상 시드가 적용된다. **시드 파일이 바뀌면 로컬 DB 데이터가 초기화된다.**
- local 프로필은 로그인 없이 기본 사용자(`kminj`)로 접속된다. `X-Dev-User` 헤더로 다른 사용자 시점을 확인할 수 있다 ([features.md §9](docs/features.md#9-로컬에서-권한-시점-바꿔-보기)).
- API 문서(Swagger): http://localhost:8080/swagger-ui.html

### 4. 프론트엔드

```bash
cd frontend
npm install
npm run dev                 # http://localhost:5173 , /api → localhost:8080 프록시
```

## 테스트·검사

| 대상 | 명령 |
| --- | --- |
| 백엔드 | `cd backend && ./mvnw test` (Testcontainers로 PostgreSQL을 띄우므로 Docker 필요) |
| 프론트엔드 | `cd frontend && npm test && npm run lint && npm run typecheck` |
| API 타입 재생성 | `cd frontend && npm run gen:api` (백엔드 실행 중이어야 함) |

## 보안 원칙

- 사내망 전용이다. 외부 API·외부 클라우드·외부 LLM을 호출하지 않는다.
- 권한은 사업 단위로 검사하고, 목록·집계에도 볼 수 있는 사업만 포함한다. 기밀 사업은 참여자 외에는 이름·상태만 보이거나 아예 보이지 않는다.
- 시드·테스트 데이터는 가상 데이터만 쓴다. 접속 정보와 비밀키는 `.env`·`application-local.yml`에 두고 커밋하지 않는다.

자세한 규칙은 [CLAUDE.md](CLAUDE.md)의 "보안 제약"을 본다.
