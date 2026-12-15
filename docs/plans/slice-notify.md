# 6b 알림 채널 (메일·메신저) 설계

- 상태: **확정 (2026-12-13, §J 추천안 전부 채택) — 6b 구현 완료 (V19), 메일 실제 발송(SMTP) 구현 (2026-12-14, §K, V22). 메신저 실제 발송은 IT 회신 뒤**
- 근거: `slice-integration.md` 6b 행(채널 인터페이스 + 가짜 발송 + 사용자별 수신 설정), 결정 I-1(6b는 가짜 발송까지)
- 실제 SMTP·메신저 연결은 6c(IT 회신 뒤, `slice-integration.md` §H-2). 이번 단계는 **새 의존성 없음**

## A. 지금 상태

- 앱 내 알림만 있다. `NotificationService.send(받는 사람들, 사업, 유형, 메시지)` 한 곳에서 만들고, 호출처는 12곳(11개 유형)이다.
- 헤더 배지가 60초마다 갱신한다. 메일·메신저는 없다.
- 보관 사업·퇴사자는 호출처에서 이미 빠진다. 메시지에 예산 금액은 들어가지 않는다.

## B. 구조

```
NotificationService.send ─┬─ notification (앱 내, 지금과 같음)
                          └─ notification_delivery (채널별 발송 대기, 같은 트랜잭션)
                                   │  커밋 뒤 (AFTER_COMMIT) + 5분마다 재시도 배치
                                   ▼
                       NotificationDispatcher → NotificationChannel (MAIL / MESSENGER)
                                                  └─ 6b: LogChannel (발송 대신 INFO 로그)
                                                     6c: SmtpMailChannel, MessengerWebhookChannel
```

- **채널 인터페이스** `NotificationChannel { String id(); boolean enabled(); void deliver(OutgoingMessage) }`
  - 6b 구현은 `LogMailChannel`·`LogMessengerChannel`: 받는 사람 계정·유형·제목만 로그에 쓴다(본문 없음).
  - 설정 `notify.channels.mail.mode: log|off` (6c에서 `smtp` 추가), `notify.channels.messenger.mode: log|off`. 기본 `log`(local), 운영 기본 `off`.
- **발송 대기 테이블**(아웃박스): 알림과 같은 트랜잭션에 넣어, 업무가 롤백되면 발송도 없고 서버가 죽어도 다시 보낸다.
- **보낼지 판정**은 넣을 때 한다: 채널이 켜져 있고, 받는 사람이 그 유형·채널을 끄지 않았고, 재직 중이고, 메일이면 주소가 있을 때만 행을 만든다. 그 외는 만들지 않는다.
- **재시도**: 실패하면 5·30·120분 뒤 다시(최대 3회), 그래도 실패면 `FAILED`로 두고 WARN 로그. 앱 내 알림은 영향 없음.
- **정리**: 보낸 지 90일 지난 발송 행은 매일 지운다(알림 원본은 남는다). 감사 로그가 아니다.

## C. 데이터 (V19)

```sql
notification_delivery (
  delivery_id, notification_id → notification, channel ('MAIL','MESSENGER'),
  recipient_id → app_user, address (메일 주소·메신저 ID, 보낼 때 값),
  status ('PENDING','SENT','FAILED'), attempts, next_attempt_at, last_error(500자), sent_at, 감사 필드
)
notification_preference (
  user_id → app_user, type (알림 유형), channel ('MAIL','MESSENGER'), enabled,
  PRIMARY KEY (user_id, type, channel), 감사 필드
)   -- 기본값과 다른 것만 저장
```

- 메일 주소는 `app_user.email`(e-HR 동기화), 메신저 ID는 로그인 계정으로 둔다. 6c에서 다르면 매핑을 추가한다.

## D. 기본 수신 설정 (결정 N-2)

| 유형 | 메일 | 메신저 | 끌 수 있나 |
|------|:----:|:-----:|------|
| `OBLIGATION_DUE` 의무 일정 D-30·14·7 | ● | ● | **메일은 못 끔** (기한 누락 0건 목표) |
| `PM_REVOKED` PM 공백 | ● | ● | **메일은 못 끔** |
| `ACCESS_REQUESTED` 기밀 열람 요청 (PM) | ● | ● | 끌 수 있음 |
| `ACCESS_DECIDED` 열람 승인·거절·회수 (PMO) | ● | ○ | 끌 수 있음 |
| `TASK_ASSIGNED`·`ISSUE_ASSIGNED` 배정 | ● | ● | 끌 수 있음 |
| `MENTIONED` 멘션 | ● | ● | 끌 수 있음 |
| `MEMBER_ADDED` 참여자 추가 | ● | ○ | 끌 수 있음 |
| `MEMBER_DEPT_CHANGED` 부서 이동 (PM) | ● | ○ | 끌 수 있음 |
| `WEEKLY_REMINDER` 주간 업데이트 미작성 | ○ | ● | 끌 수 있음 |
| `COMMENT_ADDED` 관찰 중 댓글 | ○ | ○ | 켤 수 있음 (잦아서 기본 끔) |

● 기본 켬, ○ 기본 끔. **앱 내 알림은 항상 켬**(끌 수 없음, 기록의 기준).

## E. 보내는 내용 (결정 N-3)

- 제목: `[ProjTrack] {유형 이름} · {사업명}`. 본문: 앱 내 알림 메시지 + 화면 링크(`integration.web-base-url` + 사업·대상 경로) + "수신 설정 바꾸기" 링크.
- **기밀 사업**: 사업명·메시지를 빼고 `[ProjTrack] 기밀 사업 알림이 있습니다` + 링크만. 메일·메신저는 전달·모바일 열람으로 퍼질 수 있기 때문이다.
- 예산 금액·댓글 본문 전체는 넣지 않는다(멘션은 지금 메시지처럼 앞 80자까지).
- 앱 로그에는 받는 사람 계정·유형·채널·결과만, 주소·본문은 남기지 않는다.

## F. API·화면

| API | 권한 | 내용 |
|------|------|------|
| `GET /api/v1/me/notification-settings` | 재직 사용자 | `{ channels: [{ channel, available }], items: [{ type, label, inApp: true, mail, messenger, mailLocked, messengerLocked }] }` |
| `PUT /api/v1/me/notification-settings` | 재직 사용자 | `{ items: [{ type, channel, enabled }] }` — 못 끄는 항목을 끄면 `400`. 기본값과 같아지면 행을 지운다 |
| `GET /api/v1/admin/notification-channels` | SYS_ADMIN | `[{ channel, mode, pending, failed24h, sent24h, lastError }]` (받는 사람·본문 없음) |
| `POST /api/v1/admin/notification-channels/{channel}/retry-failed` | SYS_ADMIN | `FAILED`를 다시 대기로 → 감사 로그 `NOTIFY_RETRY` |

- **내 알림 설정** 화면(`/my/notifications`): 유형 × (앱·메일·메신저) 표, 못 끄는 칸은 잠금 표시와 이유. 헤더 알림 드롭다운에 "알림 설정" 링크.
- **관리자 콘솔 "연동" 탭**에 채널 상태(모드, 대기·실패·24시간 발송 수, 실패 다시 보내기).
- 채널이 `off`면 설정 화면에 "아직 사용하지 않는 채널" 안내만 보이고 토글은 비활성.

## I. 구현 메모 (2026-12-13)

- 커밋 뒤 발송은 지금 동기 처리다(가짜 채널은 빠르다). 6c에서 SMTP처럼 느린 채널을 붙일 때 비동기로 바꾼다.
- 채널이 `off`로 바뀌면 남은 대기 건은 그대로 두고, 다시 켜지면 재시도 배치가 보낸다.
- 화면 경로는 내 업무(`/my`)에 맞춰 `/my/notifications`. 메일 본문의 사업 없는 알림 링크도 `/my`.
- 로그(가짜 채널·실패)에는 받는 사람 계정·유형·제목만, 주소·본문은 남기지 않는다.

## G. 범위 밖 (이번에 안 함)

- 실제 SMTP·메신저 발송(6c), 묶음 발송(하루 요약 메일), 방해 금지 시간, 사업별 수신 설정. 파일럿에서 알림이 많다는 의견이 나오면 묶음 발송부터 검토한다(N-5).

## H. 구현 순서

| 단계 | 내용 |
|------|------|
| 6b-1 | 수신 판정 규칙 `NotificationRouting`(순수: 기본값·잠금·사용자 설정·채널 상태·재직·주소) 테스트 먼저 → 구현 |
| 6b-2 | V19, `NotificationService.send`에서 발송 행 생성, `NotificationDispatcher`(커밋 뒤 + 재시도·정리 배치), `LogMailChannel`·`LogMessengerChannel` + 테스트(롤백 시 발송 없음, 재시도·실패, 기밀 사업 내용 숨김) |
| 6b-3 | 수신 설정 API·관리자 채널 상태 API + 테스트(잠금 400, SYS_ADMIN만) |
| 6b-4 | 화면: 내 알림 설정, 헤더 링크, 관리자 연동 탭 채널 상태 + MSW·테스트 |
| 6b-5 | 문서(api.md 알림 절, features.md, design.md 4.15, backend CLAUDE.md 알림 규칙), 커밋 |

예상 변경: 백엔드 새 파일 10여 개 + 기존 `NotificationService`·`AuditRecorder`(액션 추가)·설정, 프론트 새 화면 1개 + 헤더·관리자 탭, 문서 5개. **호출처 12곳은 바꾸지 않는다**(`send` 안에서 처리).

## K. 메일 실제 발송: 사내 SMTP (2026-12-14)

- 의존성 `spring-boot-starter-mail`(Boot BOM). 모드 `notify.channels.mail.mode: smtp` → `SmtpMailChannel`(UTF-8 일반 텍스트, 보내는 사람 이름 `ProjTrack`). 제목·본문은 §E 그대로.
- 설정 `notify.mail.*`: `host`, `port`(기본 25), `username`·`password`(있으면 인증), `from`(필수), `from-name`, `starttls`(기본 true: 서버가 지원하면 암호화), `starttls-required`(기본 false), `ssl-trust`, `timeout`(기본 10초, 연결·읽기·쓰기), `allowed-recipients`, `require-allowlist`.
  - 접속 정보는 환경 변수(`SMTP_*`, `NOTIFY_MAIL_FROM`) 또는 `application-local.yml`. 커밋하지 않는다.
  - `smtp`인데 `host`·`from`이 비었거나 형식이 틀리면 **시작 거부**. 모르는 모드도 시작 거부(전에는 경고 후 끔).
- **포트 25에서 계정·비밀번호를 쓰면** STARTTLS가 안 되는 서버에서는 비밀번호가 평문으로 간다. 서버가 STARTTLS를 지원하면 `starttls-required: true`로 바꾼다(IT 확인).
- **받는 사람 허용 목록** `allowed-recipients`(주소 또는 `@도메인`, 대소문자 무시): 값이 있으면 목록 밖 주소는 메일 발송 행을 만들지 않는다(앱 내 알림·메신저는 그대로, INFO 로그에 건수만). local 프로필은 `require-allowlist: true`라 목록 없이 `smtp`를 켤 수 없다. 개발 DB에는 e-HR에서 받은 실제 직원 메일이 있기 때문이다.
- **커밋 뒤 발송은 `notifyExecutor`**(2스레드, 대기열 1000)에서 한다. SMTP가 느려도 요청 응답을 잡지 않는다. 대기열이 차면 대기(PENDING)로 두고 5분 재시도 배치가 보낸다. `notify.dispatch.async=false`면 커밋한 스레드에서 보낸다(테스트).
- **테스트 메일** `POST /api/v1/admin/notification-channels/MAIL/test` `{ to? }`(SYS_ADMIN): 대기열을 거치지 않고 1통을 바로 보내 결과(`sent`, `error`)를 돌려준다. 허용 목록을 따른다. 감사 로그 `NOTIFY_TEST`(V22, 주소 없이 본인 여부·결과). 화면: 관리자 콘솔 "연동" 탭 알림 채널 아래.
- 운영 켜는 순서: 환경 변수 → `NOTIFY_MAIL_MODE=smtp` → 재시작 → 테스트 메일 → 채널 상태의 대기·실패 확인.

## J. 확인할 결정 (추천안)

| ID | 질문 | 추천안 |
|------|------|------|
| N-1 | 발송 방식 | **아웃박스 테이블 + 커밋 뒤 발송 + 재시도 배치**. 업무 롤백 시 발송 없음, 서버 재시작에도 유실 없음. (대안: 커밋 뒤 바로 보내고 실패는 로그만 — 단순하지만 유실) |
| N-2 | 기본 수신 설정 | §D 표. 잦은 `COMMENT_ADDED`만 기본 끔 |
| N-3 | 메일·메신저 내용 | 메시지 + 링크. **기밀 사업은 사업명·내용 없이 링크만** |
| N-4 | 못 끄는 알림 | **의무 일정 기한·PM 공백의 메일**만 잠금. 앱 내 알림은 항상 켬 |
| N-5 | 묶음 발송·방해 금지 시간 | 이번에는 안 함. 파일럿 의견 뒤 |
| N-6 | 발송 기록 보관 | 90일 뒤 발송 행만 정리(알림 원본은 유지) |
| N-7 | 운영 기본 모드 | 운영 `off`, local `log`. 6c에서 IT 회신 뒤 `smtp`·웹훅을 켠다 (그때 `spring-boot-starter-mail` 의존성 추가를 먼저 알린다) |
