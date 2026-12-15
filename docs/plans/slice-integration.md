# 슬라이스: 6단계 사내 연동 (연동 API·온보딩 브리핑 우선)

- 참고: `docs/design.md` 4.8(F8)·4.9(F9)·7.2(LLM 허브 연동)·8장, `backend/CLAUDE.md` "연동 API", `docs/plans/slice-auth-ehr.md` §9(IT 질문), `docs/plans/slice-ehr-db.md`
- 적용 스킬: `feature-slice`, `db-migration`, `history-logging`
- 상태: **계획 확정 (2026-12-13, §J 추천안 전부 채택) — 6a 구현 완료**
- 로드맵 위치: 6단계 "사내 연동". 설계서 9장의 게이트(2단계 뒤 파일럿에서 기록이 쌓이는지 확인)는 운영 쪽에서 병행한다

---

## 0. 범위와 순서

6단계 항목은 **IT 회신이 필요한 것**과 **지금 만들 수 있는 것**으로 나뉜다. 지금 만들 수 있는 것부터 하고, 나머지는 회신이 오면 가짜 구현(Fake)에서 실제 구현으로 바꾼다.

| 묶음 | 내용 | IT 회신 | 새 의존성 | 이번에 |
| --- | --- | --- | --- | --- |
| **6a** | 연동 API 기반(`/api/integration/v1/**`, 서비스 토큰 + 요청 사용자) + **F8 온보딩 브리핑**(규칙 기반, AI 없음) + 검수 고정본 | 불필요 | 없음 | **구현** |
| 6b | 알림 채널(메일·메신저): 채널 인터페이스 + 가짜 발송(로그) + 사용자별 수신 설정 (설계: `slice-notify.md`) | 메일 서버·메신저 API | 메일은 `spring-boot-starter-mail`(실제 발송 때) | **완료 (2026-12-13, 가짜까지, V19)** |
| 6c | **사내 그룹웨어 SSO** (OIDC·SAML·전용 토큰 중 그룹웨어가 지원하는 것, 계획: `slice-sso.md`) | **필수** | 방식에 따라 (`oauth2-client` 등) | 회신 뒤 |
| 6d | 그룹웨어 결재 완료·WA 법인카드 수신 (연동 API 등록 엔드포인트) | 데이터 형식·호출 주체 | 없음 | 6a의 등록 API 위에 회신 뒤 |
| — | F9 자연어 질의(RAG) | LLM 허브 쪽 워크플로우 | — | **우리 쪽은 6a 조회 API가 전부**. 허브가 호출한다 |
| — | 실제 e-HR | 조회 전용 계정 | (완료) | `slice-ehr-db.md`대로 운영 전환만 |

**범위 밖 (6a)**: 플랫폼 안에서 LLM 호출(원칙 6·보안 제약: 외부 LLM 금지, 사내 허브도 플랫폼이 부르지 않고 허브가 플랫폼을 부른다), 문서 본문 색인, 회의록 원문 저장(링크만).

---

## A. 연동 API 인증 (6a)

- 경로: `/api/integration/v1/**`. 브라우저 세션이 아니라 **서비스 계정 토큰**으로 들어온다.
- 헤더: `Authorization: Bearer <클라이언트 토큰>` + `X-Integration-User: <로그인 계정>`(요청 사용자).
- 클라이언트 등록은 **설정**으로 둔다 (`integration.clients[].id / token-sha256 / scopes`). 토큰 원문은 저장하지 않고 SHA-256 해시만 설정에 둔다. 값은 `.env`/`application-local.yml`, 커밋하지 않는다.
  - scope: `read`(조회), `write-events`(회의록·결재 이벤트 등록), `write-weekly`(주간 업데이트 등록)
- 필터(`IntegrationAuthFilter`)가 토큰을 상수 시간 비교로 검증하고, 요청 사용자를 `app_user`에서 찾아 **그 사용자로 인증 컨텍스트를 만든다**. 그 뒤로는 일반 API와 같은 `ProjectAccessChecker` 판정을 탄다.
  - 토큰 없음·불일치 `401`, 사용자 없음·재직 아님 `403`, scope 밖 `403`.
  - 요청 사용자 헤더가 없으면 `400` (허브가 "아무나"로 부르지 못하게).
- 감사: 비참여자 접근은 지금처럼 감사 로그에 남고, `detail`에 `{"via": "<client id>"}`를 붙인다. local 프로필의 `X-Dev-User`는 연동 경로에서 무시한다.

## B. 연동 조회 API (6a)

모든 응답은 **요청 사용자가 볼 수 있는 사업만**, 원본 링크(`homeUrl` = `integration.web-base-url` + `/projects/{id}`, 문서 URL)를 함께 준다.

| API | 내용 |
| --- | --- |
| `GET /projects?q=&type=&status=` | 사업 목록·상태 신호·진척률·다음 마일스톤·다음 의무 일정 |
| `GET /projects/{id}` | 사업 홈 요약 + 사람(PM·참여자) |
| `GET /projects/{id}/timeline?from=&to=&types=&q=&major=` | 타임라인 (일반 API와 같은 필터) |
| `GET /projects/{id}/decisions?validOnly=` | 결정 로그 (배경·대안·이유 포함) |
| `GET /projects/{id}/issues?status=` | 이슈 |
| `GET /projects/{id}/obligations` | 의무 일정 (정부사업) |
| `GET /projects/{id}/budget-rate` | **집행률·지연 건수만** (금액 없음, I-5) |
| `GET /projects/{id}/briefing` | 온보딩 브리핑 (C) |

## C. 온보딩 브리핑 F8 (6a)

사업 홈의 "처음 오셨나요?" 버튼 → `/projects/:id/briefing`. **AI 없이 규칙으로 모은다**(I-3). 허브가 이 결과를 받아 문장으로 다듬는 것은 허브 워크플로우의 몫이다.

| 칸 | 규칙 |
| --- | --- |
| 이 사업은 무엇인가 | 이름·유형·단계·기간·한 줄 요약·주관 부서, 정부사업이면 과제번호·전담기관·협약 기간 |
| 지금까지의 흐름 | 중요도 2 이벤트 최신 10건 + **유효한 결정 5건**(배경·이유 포함) |
| 현재 상태 | 상태 신호·사유, 진척률, 다음 마일스톤(D-day), 다음 의무 일정 |
| 알아야 할 미결 사항 | 열린 이슈(등급순 5건), 기한 초과 의무 일정, 지연 업무 수, 증빙 누락 수(정부사업) |
| 꼭 읽을 문서 | 결정·주요 이벤트에 연결된 문서 링크(연결 많은 순 5건) + 등록된 NAS 폴더 |
| 만나야 할 사람 | 활성 PM·참여자·승인권자(역할·부서), 최근 30일 기록이 많은 순 |
| 근거 | 각 항목에 타임라인 이벤트·결정·이슈 ID 링크 |

- **권한**: 사업 조회 권한 그대로(기밀은 참여자·열람 권한). 예산 금액은 넣지 않는다.
- **검수 고정본**: 활성 PM이 "이 내용으로 고정"하면 그 시점 브리핑 JSON과 PM 메모(인수인계 말)를 저장한다(`project_briefing`, 새 테이블 V16). 화면은 **고정본이 있으면 고정본 + "고정 이후 바뀐 것"(이후 주요 이벤트 수)**을 보여 주고, 현재 자동본으로 전환할 수 있다. 고정은 타임라인 `BRIEFING_PINNED`(중요도 1, 사유 = 메모 첫 줄). 고정본은 최신 1건만 쓰고 이전 것은 남겨 둔다(이력).
- 인수인계 체크리스트(설계 6.3)의 "온보딩 브리핑 생성 및 전임자 검수"가 이 기능이다.

## D. 연동 등록 API (6a 뼈대, 6d에서 실제 연결)

| API | scope | 권한 | 기록 |
| --- | --- | --- | --- |
| `POST /projects/{id}/events/meeting` `{ date, title, summary, url }` | write-events | 요청 사용자 **쓰기 권한** | 타임라인 `MEETING`(출처 `AUTO`, 중요도 1) + 문서 링크(URL) |
| `POST /projects/{id}/events/approval` `{ date, docNo, title, url, paymentId? }` | write-events | 쓰기 권한 | 타임라인 `APPROVAL_DONE`(AUTO). `paymentId`가 있으면 집행 항목의 결재 문서 번호·링크를 채운다(이미 있으면 바꾸지 않음) |
| `PUT /projects/{id}/weekly` | write-weekly | 쓰기 권한 | 일반 주간 업데이트와 같은 규칙 |

- 같은 외부 ID(`externalId`)로 다시 보내면 새로 만들지 않는다(재전송 안전). → `timeline_event.external_ref` 컬럼 + (project_id, external_ref) 부분 UNIQUE (V16).
- WA 법인카드 수신(집행 항목 `source=WA`, 입력 확인 플래그)은 데이터 형식 회신 뒤 6d에서.

## E. 마이그레이션 V16 (6a)

- `project_briefing(briefing_id, project_id FK, snapshot JSONB, note TEXT, pinned_by, pinned_at, 감사 컬럼)`
- `timeline_event.external_ref VARCHAR(100)` + `uq_timeline_event_external (project_id, external_ref) WHERE external_ref IS NOT NULL`
- 감사 로그 기존 행위로 충분 (연동 경유는 `detail.via`)

## F. 화면 (6a)

- 사업 홈 상단에 "처음 오셨나요? 온보딩 브리핑" 버튼
- `/projects/:id/briefing`: 6칸 카드, 각 항목에서 근거(타임라인·결정·이슈)로 이동, 인쇄용 레이아웃, PM에게 "이 내용으로 고정"(메모 입력) 버튼, 고정본/자동본 전환(`?view=live`)
- 관리자 콘솔(SYS_ADMIN) "연동" 탭: 등록된 클라이언트 목록(id·scope, 토큰은 안 보임)과 최근 연동 호출 수 — **6a에선 목록만**, 호출 통계는 필요하면 뒤에

## G. 작업 순서 (6a)

**6a 완료 (2026-12-13).** 구현 메모: 연동 클라이언트 목록은 관리자 콘솔 "연동" 탭(SYS_ADMIN, `GET /api/v1/admin/integration-clients`), 고정본 이력은 최근 10건만 응답. 화면 링크는 `integration.web-base-url`.


| 단계 | 내용 |
| --- | --- |
| 6a-1 | `BriefingAssembler` 규칙 테스트 먼저(순수, 정렬·상한·근거) → 구현 |
| 6a-2 | V16, `BriefingService`(조회·고정) + 테스트, 컨트롤러, 사업 홈 버튼·브리핑 화면 |
| 6a-3 | `IntegrationAuthFilter`·`IntegrationProperties` + 테스트(401·403·scope·X-Dev-User 무시), 조회 API(기존 서비스 재사용) |
| 6a-4 | 등록 API(회의록·결재·주간) + 재전송 안전 테스트 |
| 6a-5 | 문서(api.md 연동 절, features.md, design.md F8, history-logging 스킬 `BRIEFING_PINNED`·`MEETING`·`APPROVAL_DONE`), 커밋 |

## H. IT에 물을 것 (6b~6d)

1. SSO: 사내 그룹웨어 SSO로 한다 (2026-12-14). 물을 것은 `slice-sso.md` §F
2. 메일: 사내 SMTP 릴레이 주소·인증 방식, 발신 주소. 메신저: 사내 메신저 발송 API(웹훅) 유무.
3. 그룹웨어: 결재 완료 시 우리 API를 호출해 줄 수 있나요(푸시), 아니면 우리가 조회해야 하나요(폴링)? 문서 번호·링크 형식.
4. WA 법인카드: 사용 내역을 받을 수 있는 방식(API·파일)과 항목(일자·금액·가맹점·카드 소지자·결재 번호).
5. LLM 허브: 허브의 호출 주체(서비스 계정) 1개로 할지 워크플로우별로 나눌지, 허브가 요청 사용자를 전달할 수 있는지.

## J. 확인할 결정 (추천안)

| ID | 질문 | 추천안 |
| --- | --- | --- |
| I-1 | 6단계를 어떻게 나눌까 | **6a(연동 API + 온보딩 브리핑)부터**. 6b는 가짜 발송까지, 6c·6d는 IT 회신 뒤 |
| I-2 | 연동 인증 | 클라이언트별 서비스 토큰(설정, SHA-256 해시) + 요청 사용자 헤더 필수. 응답은 요청 사용자 권한으로. *(2026-12-15 Q-2: 증적자료 질의는 허브를 거치지 않고 플랫폼이 직접 한다 — `slice-evidence-qa.md`. 이 인증은 회의록·결재 등록과 기존 조회용으로 그대로)* |
| I-3 | 브리핑에 AI를 쓸까 | **안 쓴다**. 규칙으로 모으고 근거 링크를 단다. 문장 요약은 허브가 브리핑 API를 받아서 한다. *(2026-12-15 Q-2: 사내 LLM 서버가 없어 증적 챗봇도 같은 방식 — 규칙 응답 + 본문 검색을 플랫폼이 직접)* |
| I-4 | 검수 고정본 | 활성 PM만 고정, 메모 함께, 이력 보존, 타임라인 `BRIEFING_PINNED` |
| I-5 | 연동 API로 예산 금액을 줄까 | **주지 않는다**. 집행률·지연 건수만 (LLM 답변·허브 로그로 금액이 퍼지는 것을 막는다) |
| I-6 | 기밀 사업을 연동 API에 넣을까 | **넣지 않는다**. 참여자가 물어도 연동 API는 기밀 사업을 목록·조회 모두에서 뺀다(설계 8장 "기밀 사업 문서는 색인하지 않는다"를 조회까지 넓힘). 플랫폼 화면에서는 그대로 본다 |
| I-7 | 연동 등록의 출처·중요도 | 출처 `AUTO`, 중요도 1, 외부 ID로 재전송 안전. 요청 사용자에게 쓰기 권한이 있어야 한다 |
