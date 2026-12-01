# 협업 확장 로드맵 검토: 기존 설계·코드와의 비교

- 대상: [`roadmap-collab.md`](roadmap-collab.md) (협업 플랫폼 확장 로드맵 초안)
- 비교 기준: [`../design.md`](../design.md) (개정 전), [`../features.md`](../features.md) (2026-12-01 구현 상태), DB 마이그레이션 V1~V5, `AccessPolicy`, CLAUDE.md 규칙, history-logging 스킬
- 작성: 2026-12-02 · 상태: **결정 완료 (D-1~D-9 추천안 채택)**, 설계서·CLAUDE.md·features.md 반영 완료, 구현 전
- 용어: 로드맵의 "과제"는 기존 용어인 **사업(project)** 으로 통일한다.

---

## 1. 로드맵 단계별 충돌

| 단계 | 로드맵 내용 | 충돌 대상 (근거) | 충돌 내용 | 조치 |
| --- | --- | --- | --- | --- |
| 전체 | Jira식 업무 관리 | design 1.3 "제외: 상세 WBS 수준의 공정 일정 관리", 원칙 4 "입력 부담 최소화" | 업무 카드·칸반·관찰자는 입력 부담을 늘림 | 범위를 "WBS 2단계 + 업무 카드 협업"으로 재정의, 카드 추가 필드는 선택 입력 (design 1.3, 원칙 4 개정) |
| 전체 | 6단계 로드맵 | design 9장(3단계), 4장 우선순위 | F7 주간 업데이트, F8 브리핑, F9 질의가 로드맵에 없음 (목표 "주간 업데이트 작성률 90%"의 근거 기능 누락) | F7 → 2단계, F8·F9 → 6단계 (D-6) |
| 1 | 관리자 역할 재정의 | design 8장 역할표, CLAUDE.md 보안 제약, `AccessPolicy`(`ADMIN` 조회, `GOV_MANAGER`) | 시스템 관리자가 "전체 조회"에서 "사업 내용 안 봄"으로 바뀜. 연구지원을 맡는 `GOV_MANAGER`와 PMO가 겹침. e-HR 회수 알림 마지막 수신자가 `ADMIN` | 2장 규칙. `GOV_MANAGER`는 PMO로 통합 (D-1) |
| 1 | PMO 접근 감사 로그 | design 8장 "조회·수정·다운로드 이력" | 로드맵 범위가 설계서보다 좁음 | 1단계는 로드맵 범위로 기록, 테이블은 전체 범위 수용 (D-9) |
| 1 | 참여자 관리 (PM·PMO) | design 8장 "PM: 참여자 초대", `checkManage`(PM만) | PMO 관리 권한이 없음 | `canManage`에 PMO 추가 (기밀 제외) |
| 1 | 내 업무: 나에게 배정된 Task | V1 `task.assignee VARCHAR(200)` (자유 입력) | 사용자 ID가 없어 배정·멘션·알림 판정 불가 | `task.assignee_user_id` 추가, 문자열은 외부 인력·이전 데이터 표시용으로 유지 |
| 1 | 알림 화면, 배정·마감 알림 | V4 `notification.type` CHECK (2종) | 새 유형을 넣을 수 없음 | CHECK 확장 (`ASSIGNED`, `MENTIONED`, `DUE_SOON`, `OBLIGATION_DUE` 등) |
| 2 | 칸반 드래그 상태 변경 | CLAUDE.md 원칙 2, history-logging("Task 상태: 완료 외 사유 필수"), `ChangeStatusRequest` | 카드 이동마다 사유를 물으면 칸반을 쓸 수 없음 | 정방향 이동은 사유 없음, 되돌림만 사유 필수 (D-5, CLAUDE.md 원칙 2 개정, 스킬 표는 2단계에서 갱신) |
| 2 | 상태 흐름 + 지연 계산 | V1 `task.status` CHECK에 `DELAYED` 저장, CLAUDE.md "상태는 계산", `TaskCalculator.isDelayed` | `REVIEW` 없음, `DELAYED` 저장은 이미 규칙 위반 | `REVIEW` 추가, `DELAYED` 행은 `IN_PROGRESS`로 옮기고 CHECK에서 제거 |
| 2 | 카드 담당 지정 | history-logging("담당자 변경 사유 필수"), `TaskService.update`(미지정→A도 사유 필요) | 첫 배정에도 사유를 물음 | 첫 배정은 사유 없음, A→B만 사유 필수 (D-5) |
| 2 | 공통 첨부 (NAS 링크) | V1 `document_link`/`document_ref`(`ref_type` 3종), 원칙 "원본은 링크" | 대상 유형 부족, `document_link`에 `project_id` 없음 | `document_ref` 확장, `document_link.project_id` 추가 (3장) |
| 2 | 이슈·결정 등록 | design 4.4, 8장 "결정 확정은 PM" | 충돌 없음 | 결정 확정 = PM (`checkManage`, PMO는 관리 권한이 있어도 결정 확정은 하지 않음) |
| 2 | 카드 이동 타임라인 | design 4.3 "주요 이벤트만", 원칙 "1사업 1홈" | 최근 동향이 카드 이동으로 덮임 | 카드 상태 이벤트는 `importance=0`, 사업 홈은 `importance ≥ 1`만 |
| 3 | 결재 문서 번호·링크, 출처 | V1 `payment` | 컬럼 없음 | 컬럼 추가 |
| 3 | 비목별 집행률 | V1 `budget_line.spent`, `payment.timing_type`·`status`(DELAYED), "집계 값 저장 금지" | 집계·계산 값이 저장 컬럼으로 존재 | 계산 값으로 바꾸고 쓰지 않음 |
| 3 | 금액 마스킹 | `BudgetAmountMasker` (auth 패키지에서 계산·변환) | 계산은 `*Calculator`, 변환은 응답 DTO 규칙 위반 (2차 리뷰 지적) | 3단계에서 이동. PMO 금액 열람 (D-7) |
| 4 | 증빙 체크리스트 | V1 `budget_line.evidence_status` 저장 | 계산 값 저장 | 체크리스트에서 계산 |
| 4 | 의무 일정 알림 | V1 `obligation.status='OVERDUE'` 저장, design 시나리오 C | 계산 값 저장 | 기한 초과는 계산, 알림은 스케줄러 |
| 4 | 증빙 유형 코드표 | 로드맵 2.1 "SYS_ADMIN: 코드표" | 업무 기준 코드의 관리 주체가 모호 | 증빙 유형·사업 템플릿 = PMO, 시스템 코드 = SYS_ADMIN (D-8) |
| 4 | 정산용 엑셀 | backend/CLAUDE.md "새 의존성 전 알림", design 8장 다운로드 감사 | xlsx 라이브러리 필요, 다운로드 감사 대상 | 4단계 계획서에 의존성 명시, 다운로드 감사 기록 |
| 5 | 사업 보관(종료) | V1 `project.status`(신호 + CLOSED 저장) | 계산 신호와 생애주기가 한 컬럼에 섞임 | 보관은 별도 컬럼(`archived_at`·`archived_by`·사유), 보관 사업은 읽기 전용 |
| 6 | RAG 검색 | CLAUDE.md "외부 LLM 금지", design 4.9 | 기밀 사업 문서 색인 시 권한 밖 노출 위험 | 사내 LLM 허브만, 결과는 `scopeOf`로 거름, 기밀 문서는 색인 제외 |

---

## 2. 관리자 역할 재정의 (SYS_ADMIN / PMO)

### 2.1 AccessPolicy 규칙 (구현 지침)

조회 범위와 함께 **접근 근거(basis)**를 돌려준다. 감사 기록은 순수 함수가 아닌 `ProjectAccessChecker`가 근거를 보고 남긴다.

| 판정 | 현재 (0.5.0) | 변경 |
| --- | --- | --- |
| 전역 역할 | `ADMIN`, `FINANCE`, `GOV_MANAGER` | `SYS_ADMIN`, `PMO`, `FINANCE` (`GOV_MANAGER` → `PMO` 데이터 이전) |
| 시스템 관리자의 사업 조회 | 일반 조회만 / 기밀 이름·상태 | 없음 (목록 제외, 상세 403) |
| PMO, 일반·대외비 | — | 조회 + 관리(참여자·PM·사업 정보·보관). 업무 내용 쓰기 없음 (D-2) |
| PMO, 기밀 | — | 이름·상태만. 열람 권한(`project_access_grant`)이 있으면 조회만 |
| 열람 권한 | — | 대상 사용자·사업·승인자(사업 PM)·사유·만료일(최대 30일) (D-3) |
| 소관 팀장 | 일반 조회 / 기밀 이름·상태 | 그대로 |
| `canManage` | 활성 PM | 활성 PM 또는 PMO(기밀 제외). 단 결정 확정은 PM만 |
| `canWrite` | PM·MEMBER | 그대로 |
| 예산 금액 | PM·APPROVER·FINANCE·정부사업 GOV_MANAGER | PM·APPROVER·FINANCE·PMO (기밀은 열람 권한이 있을 때만) (D-7) |
| 접근 근거 | — | `MEMBER` / `DEPT_HEAD` / `PMO` / `GRANT`. `PMO`·`GRANT`면 감사 기록 |
| e-HR 알림 마지막 수신자 | 주관 부서 팀장 → `ADMIN` | 주관 부서 팀장 → `PMO` |

**코드 영향**: `AccessPolicy`, `ProjectScope`, `ProjectAccessChecker`, `EhrSyncService.escalation`, `EhrSyncAdminService`(SYS_ADMIN), `app_user_role` CHECK 마이그레이션, 시드(PMO 1명, ADMIN 정리), `AccessPolicyTest`·`LocalProfileSeedAccessTest` 갱신.

### 2.2 문구 반영 위치

- CLAUDE.md "보안 제약": 관리자 분리, 기밀 열람 권한, 감사 로그, 예산 금액 대상, "1단계 구현 전까지는 현재 코드 규칙" 주석
- features.md 6장: 현재 규칙 표는 유지하고 "로드맵 1단계에서 바뀌는 규칙 (예정)" 소절 추가 (구현 전이므로)
- design.md 3장 사용자표, 8장 역할표·보안등급·감사 로그

---

## 3. 업무 카드(Task 확장)와 WBS·간트의 공존

### 3.1 한 데이터, 세 가지 보기

| 보기 | 단위 | 바꿀 수 있는 것 |
| --- | --- | --- |
| WBS·간트 | 공정 + 세부 Task (계층·일정 막대) | 계획 일정(사유 필수), 진행률, 담당 |
| 칸반 보드 | 세부 Task (공정은 묶음·필터, 하위가 없는 공정만 카드) | 상태(드래그), 담당, 우선순위 |
| 내 업무 | 여러 사업에서 나에게 배정된 세부 Task | 상태, 댓글 |

### 3.2 필드 대응 (`task` 확장, 새 테이블 없음)

| 업무 카드 | 컬럼 | 비고 |
| --- | --- | --- |
| 담당자 | `assignee_user_id` (신규, FK) | 기존 `assignee` 문자열은 외부 인력·이전 데이터용 |
| 마감일 | `planned_end` (기존) | 바꾸면 기존 일정 변경 규칙(사유 필수) |
| 상태 | PENDING → IN_PROGRESS → REVIEW → DONE | `DELAYED`는 계산 값으로만 |
| 우선순위 | `priority` (신규, 선택) | HIGH/MID/LOW |
| 관찰자 | 공통 `watcher` | 3.4 |
| 진행률 | `progress` (기존) | DONE이면 100, REVIEW는 미완료 (calc-rules에 추가) |

### 3.3 이력 규칙 (D-5)

| 변경 | 사유 | 기록 |
| --- | --- | --- |
| 정방향 상태 이동 | 없음 | `STATUS_CHANGED` (importance 0) |
| 상태 되돌림 | 필수 | `STATUS_CHANGED` (importance 1) |
| 첫 배정 | 없음 | `ASSIGNED` 알림 |
| 담당 변경 | 필수 | `MEMBER_CHANGED` |
| 마감일 변경 | 필수 | `SCHEDULE_CHANGED` |

### 3.4 공통 댓글·멘션·첨부·관찰자

대상 유형 + 대상 ID에 **`project_id`를 함께 저장**한다(대상은 DB 외래 키로 묶을 수 없으므로, 권한 판정·목록 조회를 한 번에 하기 위해).

```sql
comment (
  comment_id BIGSERIAL PK,
  project_id BIGINT NOT NULL REFERENCES project,
  target_type VARCHAR(20) NOT NULL CHECK (target_type IN ('TASK','ISSUE','DECISION','PAYMENT','OBLIGATION')),
  target_id BIGINT NOT NULL,
  parent_comment_id BIGINT REFERENCES comment,   -- 답글 1단계
  author_user_id BIGINT NOT NULL REFERENCES app_user,
  body TEXT NOT NULL,
  edited_at TIMESTAMPTZ, deleted_at TIMESTAMPTZ, -- 삭제는 흔적 유지
  + 감사 컬럼
)  INDEX (target_type, target_id, created_at), INDEX (project_id)

comment_mention (comment_id, user_id, PK(comment_id, user_id))          -- 저장 시 MENTIONED 알림
watcher (target_type, target_id, user_id, project_id, PK(target_type, target_id, user_id))

-- 첨부는 기존 구조 확장
document_link + project_id, source ('NAS','URL'), nas_path               -- fileKey(메모리 키)는 저장하지 않음
document_ref.ref_type CHECK + 'TASK','ISSUE','PAYMENT','OBLIGATION','COMMENT'
```

- `TargetResolver`가 (유형, ID) → 존재 확인·`project_id` 확인 후 권한 검사
- 댓글 = 조회 권한이면 작성 가능 (design 8장 "팀장·경영진: 코멘트"), 기밀 마스킹 대상은 불가. 수정·삭제는 본인만
- 사업을 볼 수 없는 사람을 멘션하면 알림을 보내지 않고 작성자에게 안내
- 댓글은 타임라인에 넣지 않음. 대상 삭제 시 댓글·관찰자 정리
- 담당자·작성자·멘션된 사람은 관찰자로 자동 등록

---

## 4. 결정 사항 (2026-12-02, 추천안 채택)

| ID | 질문 | 결정 |
| --- | --- | --- |
| D-1 | `GOV_MANAGER`를 PMO로 합치는가 | 합친다 |
| D-2 | PMO가 비참여 사업의 업무 내용을 수정하는가 | 아니다. 관리(참여자·PM·사업 정보·보관)만, 내용 수정은 참여자로 들어가서 |
| D-3 | 기밀 열람 권한의 승인자·기간 | 사업 PM 승인, 최대 30일, 감사 로그 |
| D-4 | PMO 범위에 사내 사업 포함 | 포함 (전체 사업) |
| D-5 | 업무 카드 상태 변경 사유 | 정방향·첫 배정은 사유 없음, 되돌림·담당 변경·일정 변경은 사유 필수 |
| D-6 | F7·F8·F9 위치 | F7 → 2단계, F8·F9 → 6단계 |
| D-7 | PMO 예산 금액 열람 | 본다 (기밀은 열람 권한이 있을 때만) |
| D-8 | 증빙 유형·사업 템플릿 관리 주체 | PMO (시스템 코드만 SYS_ADMIN) |
| D-9 | 감사 로그 범위 | 1단계는 로드맵 범위로 기록, 테이블은 전체 범위 수용 |

## 5. 반영한 문서

| 문서 | 반영 내용 |
| --- | --- |
| `docs/design.md` | 1.2 목표(협업), 1.3 범위, 원칙 2·4, 3장 사용자표, 4장 기능표(F12~F18, 단계 재배치), 4.10 업무 카드 연동, 4.11 금액·결재 필드, 4.12~4.18 신설, 5장 데이터 모델(필드·신규 엔티티·계산 값 각주), 6.1 운영 주기, 8장 역할표·보안등급·감사 로그·RAG, 9장 6단계 로드맵·게이트, 10장 미결·결정 사항 |
| `CLAUDE.md` | 원칙 2(업무 카드 사유 규칙), 보안 제약(관리자 분리·기밀 열람·감사 로그·예산 금액·구현 전 주석), 도메인 용어(업무 카드, PMO/SYS_ADMIN) |
| `docs/features.md` | 6장에 "로드맵 1단계에서 바뀌는 규칙 (예정)" 소절, "아직 없는 기능"에 로드맵 링크 |

## 6. 후속 작업 (구현 시점)

- history-logging 스킬 표의 "Task 상태 변경" 행을 D-5에 맞게 수정 (2단계)
- calc-rules 스킬에 REVIEW 상태와 진척률 규칙 추가 (2단계)
- `roadmap-collab.md` 4.1~4.5 프롬프트의 "과제"를 "사업"으로, `GOV_MANAGER` 언급을 PMO로 맞춤 (각 단계 계획서 작성 시)
