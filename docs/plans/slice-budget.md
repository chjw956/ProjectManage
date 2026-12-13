# 슬라이스: 로드맵 3단계 "비용"

- 근거: [`roadmap-collab.md`](roadmap-collab.md) 4.3, [`../design.md`](../design.md) 4.6(정부사업 모듈)·4.11(예산 집행 현황), 참고 화면 [`../reference_screens/`](../reference_screens/)의 `예산 집행 현황`·`월별 소계`·`월별 누계`, 결정 [`roadmap-collab-review.md`](roadmap-collab-review.md) D-2·D-7
- 적용 스킬: `feature-slice`, `calc-rules`(§4·§5 예산 규칙), `history-logging`, `db-migration`
- 상태: **계획 확정 (2026-12-13, §J 추천안 전부 채택) — 3a·3b 구현 완료 (2026-12-13)**
- 진행 방식: 단계마다 `./mvnw test`·`npm test`·lint·typecheck 통과 → 커밋

---

## 0. 범위

| # | 기능 | 대상 사업 | 끝나면 |
| --- | --- | --- | --- |
| A | 기준 이벤트 (예: JV 설립) | 사내·정부 | 집행 시기(설립 전·후)를 가르는 기준일을 두고, 바꾸면 사유와 함께 남는다 |
| B | 집행 항목 등록·수정·실집행 입력 | 사내·정부 | 선금·중도금·잔금의 계획·실집행, 집행 주체, 결재 문서 번호·링크를 관리한다 |
| C | 예산 집행 현황 화면 (F11) | 사내·정부 | 필터, 입력 점검 배너, 요약 카드, 목록·일정 보기, 월별 소계·누계 |
| D | 협약 정보 (F6 일부) | 정부 | 과제번호·전담기관·협약 기간·정부출연금·기업부담금 |
| E | 비목 예산과 비목별 집행률 (F6 일부) | 정부 | 비목별 예산 대비 집행을 본다 |
| F | 연동 | — | 예산 지연이 상태 신호(주의)에 반영, 집행 항목에 댓글·첨부 |

**나눠서 구현하기를 추천한다 (B-1)**: 3a(A·B·C·F) → 3b(D·E). 예산 집행 현황은 사내 사업(JV 등)에도 쓰여 협약·비목과 독립적이고, 3a만으로 참고 화면 3장이 완성된다. 3b는 3a의 집행 항목에 비목 연결만 더한다.

**범위 밖**: WA 법인카드 연동(6단계, 출처 필드만 둔다), 증빙 체크리스트(4단계), 의무 일정(4단계), 집행 항목 엑셀 일괄 등록(필요하면 3단계 뒤에 따로), 재무의 "집행 확인" 절차(B-5).

---

## A. 기준 이벤트

- 사업당 **1개**로 시작한다 (B-2). 화면은 참고 화면 상단 카드: 명칭(예: "JV 설립 시점"), 예정일(비워 둘 수 있음), 메모, 저장, "미정으로 되돌리기".
- 기준일이 바뀌면(값 → 다른 값, 값 → 미정, 미정 → 값) **사유 필수**, 타임라인 `BASE_EVENT_CHANGED` (중요도 1, 요약 `JV 설립: 2027-03-01 → 미정`). 명칭·메모만 바꾸면 기록 없음.
- 설계서 4.11의 "결정 로그에도 기록"은 자동으로 하지 않는다. 결정 등록은 PM 권한·이유·대안이 필요한 별도 행위라, 필요하면 PM이 결정 로그에 직접 남긴다 (B-6).
- 기준일이 바뀌면 시기 분류는 조회 시 다시 계산되므로 따로 재분류하지 않는다.

## B. 집행 항목

### 필드

| 필드 | 저장 | 설명 |
| --- | --- | --- |
| `name` | 추가 (V10) | 항목명 (예: "기계(수세/코팅 개조 공사)") — **V1에 없어 추가** |
| `pay_type` | 있음 | `ADVANCE` 선금 / `INTERIM` 중도금 / `FINAL` 잔금 / `OTHER` 기타 |
| `executor_type` | 있음 (값 정리) | `OWN` 자사 / `PARTNER` 상대사 / `JOINT` 양사 공동 / `JV` 법인 / null 미지정 (B-4) |
| `planned_date`, `planned_amount` | 있음 | 계획일·계획금액(원). 계획금액은 미정(null) 허용 |
| `actual_date`, `actual_amount` | 있음 | 실집행일·집행금액(원). 둘 다 있거나 둘 다 없어야 한다 |
| `check_flag` | 있음 | "입력 확인 필요" 표시 (사람이 켠다) |
| `approval_doc_no`, `approval_doc_url` | 추가 | 그룹웨어 결재 문서 번호·링크 (링크는 http·https만) |
| `source` | 추가 | `MANUAL`(기본) / `WA` — WA 연동은 6단계, 지금은 MANUAL만 만든다 |
| `budget_line_id` | 있음 | 3b에서 사용 (정부사업 비목 연결) |
| `base_event_id` | 있음 | 쓰지 않는다. 사업당 기준 이벤트 1개로 시기를 판정한다 (B-2) |
| `memo` | 추가 | 비고 |

**계산 값으로 바꾸고 지우는 컬럼 (V10)**: `payment.status`, `payment.timing_type`, `payment.evidence_url`(→ 공통 첨부), `budget_line.spent`. 설계서 5장 각주대로 저장하지 않는다. `budget_line.evidence_status`는 4단계 증빙 체크리스트에서 정리한다.

### 상태·시기 (계산, calc-rules §4·§5)

| 값 | 규칙 |
| --- | --- |
| 상태 `PAID` 집행 | 실집행일 있음 |
| 상태 `DELAYED` 지연 | 실집행일 없음 + 오늘 > 계획일 |
| 상태 `PLANNED` 예정 | 그 외 (계획일 미정 포함) |
| 시기 `BEFORE` 설립 전·선투자 / `AFTER` 설립 후 / `UNCLASSIFIED` 미분류 | 비교일(실집행일, 없으면 계획일) < 기준일 → BEFORE, ≥ → AFTER, 기준일·비교일 미정 → 미분류 |
| 입력 불완전 | 계획금액 미정, 집행 주체 미지정, 입력 확인 필요 중 하나 → **합계에서 제외**하고 종류별 건수 반환 |

### 이력 (history-logging)

| 변경 | 사유 | 타임라인 |
| --- | --- | --- |
| 등록 (계획만) | 없음 | 기록 없음 (2단계 Task 생성과 같은 규칙) |
| 실집행 입력 (미집행 → 집행) | 없음 | `PAYMENT_EXECUTED` 중요도 1 (`기계 개조 공사 선금 416백만원 집행`) |
| 계획일·계획금액 변경 | **필수** | `PAYMENT_CHANGED` (`항목: 계획 2027-01-10 → 2027-02-10, 계획금액 100 → 120백만원`) |
| 실집행 수정·취소 (집행 → 다른 값·미집행) | **필수** | `PAYMENT_CHANGED` |
| 삭제 | **필수** | `PAYMENT_DELETED` |
| 이름·구분·주체·결재 문서·메모·입력 확인 표시 | 없음 | 기록 없음 |

- **타임라인 요약에 금액을 넣으면 금액을 볼 수 없는 참여자에게 노출된다.** 금액이 들어가는 요약·전후 상태는 금액 없이 남기고(`… 선금 집행`), 금액은 전후 상태 JSON에만 넣어 타임라인 API가 `canViewBudgetAmount`가 아니면 지운다 (B-7).

### 권한

| 행위 | 누가 |
| --- | --- |
| 조회 (목록·요약·월별) | 사업 조회 권한. 금액은 `canViewBudgetAmount`(PM·승인권자·재무·PMO, 기밀은 열람 권한이 있을 때만)만, 그 외는 집행률·건수만 |
| 기준 이벤트 수정, 집행 항목 등록·수정·삭제 | **활성 PM** (B-3) |
| 댓글 | 조회 권한 (공통 규칙) |

## C. 예산 집행 현황 화면 `/projects/{id}/budget`

참고 화면 레이아웃을 따른다. 사이드바 사업 메뉴에 "예산" 추가.

1. 제목·설명, 우측 "+ 새 집행 항목" (PM만)
2. 기준 이벤트 카드 (§A)
3. 필터: 항목 검색, 구분, 주체, 시기, 상태 / 목록·일정 전환 / `n / 전체건`
4. 안내 문구 "조회 조건에 해당하는 합계 · 단위: 백만원 · 집행률 = 집행 총액 ÷ 계획 총액"
5. 입력 점검 배너: `입력 확인 n건 · 계획금액 미정 n건 · 집행 주체 미지정 n건. 입력이 불완전한 금액은 합계에서 제외합니다.` (0건이면 숨김)
6. 요약 카드 4개: 계획 총액, 집행 총액, 집행률, 지연 건수 (금액 권한 없으면 금액 카드는 `—`)
7. 일정 보기: 구분별 그룹(건수 배지, 펼치기·접기), 항목 행(이름·상태 배지·`계획 n백만원 · 주체 · 시기`), 계획일 마름모·실집행일 원, 오늘 빨간 선, 기준일 보라 점선·라벨. 주 단위/기간 축소, ← 오늘 → (WBS 간트 컴포넌트의 축·이동 로직을 재사용)
8. 목록 보기: 표(구분, 항목, 주체, 계획일, 계획금액, 실집행일, 집행금액, 상태, 시기, 결재 문서)
9. 월별 소계 표, 월별 누계 표 (기준 이벤트가 있는 달 강조·라벨)
10. 항목 클릭 → 상세 모달: 수정 폼(사유 칸은 사유가 필요한 변경일 때만 필수), 실집행 입력, 댓글·첨부(공통 컴포넌트)

필터는 **요약·월별에도 적용**된다 ("조회 조건에 해당하는 합계").

### API (요약)

| API | 내용 |
| --- | --- |
| `GET /api/v1/projects/{id}/budget?q=&payType=&executor=&timing=&status=` | `{ baseEvent, items[], summary, inputCheck, monthly[] }` 한 번에 (월별 소계·누계는 같은 행 배열에 `planned, executed, cumPlanned, cumExecuted, remaining, cumRate, isBaseEventMonth`) |
| `PUT …/budget/base-event` | `{ name, plannedDate, memo, reason }` |
| `POST …/payments` / `PUT …/payments/{paymentId}` / `DELETE …/payments/{paymentId}` (본문 `reason`) | 집행 항목 |
| `GET …/payments/{paymentId}` | 상세 |

- 금액은 원 단위로 받고(B-8), 응답은 `BudgetAmountMasker`를 거쳐 백만원·마스킹.
- 댓글·첨부 대상에 `PAYMENT` 추가 (`TargetResolver`). DB CHECK는 V7에 이미 있다.

## D. 협약 정보 (3b, 정부사업만)

- `GET/PUT /api/v1/projects/{id}/grant`: 과제번호, 전담기관, 협약 시작·종료일, 정부출연금, 기업부담금. 사업 유형이 `GOV`가 아니면 404.
- 협약 기간·금액 변경은 **사유 필수**, 타임라인 `GRANT_CHANGED` (설계서 4.6 "협약 변경 이력": 사유·변경 전후). 승인일은 사유 칸에 적는다 (별도 필드는 실제 사용을 보고 추가).
- 쓰기: 활성 PM과 PMO(사업 정보 관리, D-2. 기밀은 제외). 금액은 예산 금액 규칙대로 마스킹.
- 화면: 예산 화면 상단의 정부사업 탭 또는 사업 홈 카드 (B-9).

## E. 비목 예산·집행률 (3b)

- `budget_line`: 비목명, 예산(원). 등록·수정·삭제는 활성 PM, 예산 변경은 **사유 필수** `BUDGET_CHANGED`.
- 집행 항목에 비목 선택(정부사업만). 비목 집행액 = 그 비목에 연결된 집행 항목의 집행금액 합 (계산, 입력 불완전 항목 제외 규칙 동일).
- 비목별 표: 비목, 예산, 집행액, 집행률, 잔액, 미연결 집행 건수. 비목 합계가 정부출연금+기업부담금과 다르면 경고.

## F. 연동

- 상태 신호: `ProjectStatusCalculator`의 `paymentDelays`를 채운다(대시보드·사업 홈). 지연 1건 이상 → 주의 `예산 집행 지연 n건`. 지연 건수는 금액이 아니므로 누구에게나 보인다.
- 대시보드 카드에는 예산 표시를 추가하지 않는다 (5단계 관리자 콘솔의 예산 집행률 열에서).

---

## H. 데이터 모델 (V10 = 3a, V11 = 3b)

```sql
-- V10
ALTER TABLE payment
  ADD COLUMN name VARCHAR(300),                -- 기존 행은 '구분 + 계획일'로 채운 뒤 NOT NULL
  ADD COLUMN approval_doc_no VARCHAR(100),
  ADD COLUMN approval_doc_url VARCHAR(2000),
  ADD COLUMN source VARCHAR(10) NOT NULL DEFAULT 'MANUAL' CHECK (source IN ('MANUAL','WA')),
  ADD COLUMN memo TEXT,
  DROP COLUMN status, DROP COLUMN timing_type, DROP COLUMN evidence_url;
-- executor_type: 기존 자유 입력('자사' 등) → 코드로 변환, 모르는 값은 NULL(미지정) + check_flag = TRUE
ALTER TABLE payment ADD CONSTRAINT ck_payment_executor CHECK (executor_type IN ('OWN','PARTNER','JOINT','JV'));
ALTER TABLE payment ADD CONSTRAINT ck_payment_actual_pair CHECK ((actual_date IS NULL) = (actual_amount IS NULL));
CREATE UNIQUE INDEX uq_base_event_project ON base_event(project_id);   -- 사업당 1개 (B-2)
-- timeline_event.type은 CHECK가 없어 새 유형(BASE_EVENT_CHANGED, PAYMENT_EXECUTED, PAYMENT_CHANGED, PAYMENT_DELETED)에 스키마 변경이 필요 없다

-- V11
ALTER TABLE budget_line DROP COLUMN spent;
-- payment.budget_line_id FK는 V1에 있음. 새 이벤트 유형 GRANT_CHANGED, BUDGET_CHANGED
```

- 시드(`R__seed_local.sql`): 가상 사업명·금액만. JV 사업에 집행 항목 10여 건(설립 전·후, 지연, 계획금액 미정, 주체 미지정, 초과 집행 포함)을 넣어 화면의 모든 상태가 보이게 한다.

## I. 테스트

| 구분 | 케이스 |
| --- | --- |
| `PaymentCalculatorTest` (순수, **먼저 작성**) | calc-rules 필수 케이스 전부: 기준일 미정 → 미분류, 비교일 = 기준일 → 설립 후, 실집행일이 있으면 실집행일로 비교, 계획금액 미정은 합계 제외·건수 집계, 계획 총액 0 → 집행률 null, 오늘 = 계획일 지연 아님 / 다음 날 지연, 계획만 있는 달·빈 중간 달 행, 초과 집행 → 잔여 음수, 기준 이벤트 달 표시 |
| `BudgetServiceTest` | 권한(PM만 쓰기, 참여자·PMO 쓰기 403), 금액 마스킹(참여자는 금액 null·집행률만), 이력 규칙 표의 각 행(사유 필수 400, 이벤트 유형·요약), 실집행 쌍 검증, 필터가 요약·월별에 적용, 다른 사업의 항목 404 |
| ~~`TimelineServiceTest` (확장)~~ → `BudgetServiceTest`에 둠 | 금액 권한 없는 사용자에게 집행 이벤트 전후 상태의 금액이 지워짐 (실제 집행 이벤트를 만들어 확인해야 해서 예산 테스트에 함께 둔다) |
| 프론트 | 예산 화면: 배너 0건 숨김, 금액 마스킹 표시, 필터 → 요약 반영, PM이 아니면 등록 버튼 없음, 사유 필요한 변경에서만 사유 필수 |

## J. 결정 필요

| ID | 질문 | 결정 (2026-12-13, 모두 추천안) |
| --- | --- | --- |
| B-1 | 나눠서 구현할지 | **3a(기준 이벤트·집행·예산 집행 현황·연동) → 3b(협약·비목)** 두 PR |
| B-2 | 기준 이벤트 개수 | **사업당 1개** (참고 화면과 같음). 테이블은 1:N이지만 UNIQUE로 막고, 필요해지면 푼다 |
| B-3 | 집행 항목·기준 이벤트 쓰기 권한 | **활성 PM만**. 참여자는 금액을 볼 수 없어(D-7 금액 규칙) 금액을 쓰게 할 수 없다. PMO는 업무 내용을 고치지 않는다(D-2) |
| B-4 | 집행 주체 | **코드 4개(자사·상대사·양사 공동·법인) + 미지정**. 상대사 이름은 사업마다 다르지만 필터·집계를 위해 코드로 둔다 |
| B-5 | 재무의 "집행 확인"(설계서 8장) | **이번 범위 밖**. 재무는 금액 조회만. 확인 절차는 WA 연동(6단계)·증빙(4단계) 때 함께 정한다 |
| B-6 | 기준일 변경을 결정 로그에도 남길지 (설계서 4.11) | **타임라인만 자동**, 결정 로그는 PM이 필요할 때 직접. 설계서 문구를 이렇게 고친다 |
| B-7 | 타임라인의 집행 금액 노출 | **요약에 금액을 넣지 않고**, 전후 상태의 금액은 금액 권한이 없으면 지운다. history-logging 요약 예시도 고친다 |
| B-8 | 금액 입력 단위 | **원 단위 입력**(천 단위 구분 표시), 표시는 백만원. 정산이 원 단위라 백만원 입력은 반올림 오차가 생긴다 |
| B-9 | 협약 정보 위치 (3b) | 예산 화면 상단 "정부사업" 섹션 (협약 카드 + 비목 표). 4단계 의무 일정이 붙으면 별도 화면으로 뺀다 |

## K. 단계별 작업

| 단계 | 내용 |
| --- | --- |
| 3a-1 | `PaymentCalculator` 테스트 먼저 → 구현 |
| 3a-2 | V10, 엔티티, 시드 |
| 3a-3 | 기준 이벤트·집행 항목 서비스 + 이력 + 권한·마스킹 테스트, 타임라인 금액 지우기 |
| 3a-4 | 컨트롤러, `docs/api.md`, OpenAPI → `npm run gen:api` |
| 3a-5 | 상태 신호 `paymentDelays`, 댓글·첨부 대상 `PAYMENT` |
| 3a-6 | 화면 (예산 집행 현황·상세 모달·사이드바) → `features.md`·`design.md`·스킬 표 갱신 → **3a 커밋·PR** (3a-1~3a-6 완료) |
| 3b-1 | V11, 협약·비목 서비스·테스트 |
| 3b-2 | 비목 연결·비목별 집행률, 화면 → 문서 → **3b 커밋·PR** (3b-1~3b-2 완료) |

**3b 구현 메모**
- API: `GET/PUT …/grant`(협약 + 비목 표를 한 번에), `POST/PUT/DELETE …/grant/lines[/{lineId}]`. 집행 항목 요청·응답에 `budgetLineId`.
- 비목 쓰기 권한은 활성 PM만(B-3과 같은 기준), 협약 쓰기는 관리 권한(PM·PMO).
- 비목 등록·이름 변경은 기록하지 않는다. 예산 변경·삭제만 `BUDGET_CHANGED`(사유 필수). 비목을 지우면 연결된 집행은 미연결로 돌린다.
- `mismatch`는 금액 권한이 없으면 `null`(합계를 짐작하지 못하게).
- `budget_line.evidence_status`는 4단계 증빙 체크리스트에서 정리한다(V11에서는 `spent`만 삭제).
