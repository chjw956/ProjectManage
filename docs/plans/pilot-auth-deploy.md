# 파일럿 개발 준비: 로그인(D-1)·배포 구성(D-2)

- 상태: **확정 (2026-12-13, §E 추천안 전부 채택)** — D-1 로그인·D-2 배포 구성 구현됨, 실제 AD·서버 확인은 IT 회신 뒤
- 근거: `pilot-prep.md` T-1·T-2·T-3, 결정 P-4(AD 계정 로그인, 임시 로컬 비밀번호 계정 없음)
- **이후 (2026-12-14)**: 운영 로그인은 사내 그룹웨어 SSO로 바꾼다 → `slice-sso.md`. 이 문서의 세션·CSRF·감사 로그 설계는 그대로 쓰고, AD 폼 로그인은 SSO가 늦어질 때의 파일럿 경로·그룹웨어 장애 때 비상 경로로 남긴다 (SSO-3·SSO-4)
- 지금: local 프로필은 `X-Dev-User`로 자동 로그인, **그 외 프로필은 임시 httpBasic이고 사용자 저장소가 없어 아무도 로그인할 수 없다.** 배포 설정 파일·운영 프로필·절차 문서가 없다.

---

## A. 로그인 (D-1)

### A-1. 흐름

```
브라우저 /login (아이디·비밀번호)
  → POST /api/auth/login
      → AD 인증 (LDAPS 바인드)                       실패: 401 "아이디 또는 비밀번호가 맞지 않습니다"
      → app_user 찾기 (AD 계정 = username)            없음·재직 아님: 403 "사용 권한이 없는 계정입니다"
      → 세션 발급 (쿠키 JSESSIONID), CSRF 토큰 쿠키
  → 이후 모든 /api/v1/** 는 세션으로 인증 (지금 코드의 CurrentUserProvider 그대로)
POST /api/auth/logout → 세션 폐기
GET  /api/auth/config → { mode: "form" } (SSO로 바뀌면 "redirect" + 주소, 화면이 이걸 보고 바뀐다)
```

- **비밀번호는 저장하지 않는다.** AD에 바인드해 확인만 한다. 로그·감사 로그에도 남기지 않는다.
- 권한 판정은 지금처럼 동기화된 `app_user`·`project_member`만 본다. 로그인 때 AD 그룹은 쓰지 않는다(역할은 관리자 콘솔에서).
- **local 프로필은 바뀌지 않는다**(`X-Dev-User`). 테스트도 그대로(`loginAs`, MockMvc `user()`).
- 연동 API 체인(`/api/integration/**`, 토큰)과 OnlyOffice 콜백·문서 서버 스트림 예외는 그대로 둔다.
- `httpBasic`은 지운다(브라우저 기본 로그인 창이 뜨지 않게). 인증이 없으면 `401` JSON만.

### A-2. 세션·보안 설정

| 항목 | 값 |
|------|------|
| 세션 | 서버 세션(메모리, 서버 1대), 유휴 **60분** (`server.servlet.session.timeout`), 로그인 시 세션 ID 교체(고정 공격 방지) |
| 쿠키 | `HttpOnly`, `Secure`(HTTPS), `SameSite=Lax`, 경로 `/` |
| CSRF | **켠다.** 쿠키 세션이 생기므로 필요하다. `XSRF-TOKEN` 쿠키 → axios가 같은 출처 요청에 `X-XSRF-TOKEN`을 자동으로 붙인다. 제외: 로그인, OnlyOffice 콜백, 연동 API(별도 무상태 체인) |
| 잠금 | 같은 계정 **10분에 5회 실패 → 15분 로그인 거부**(서버 메모리). AD 자체 잠금 정책과 별개로, AD를 잠그기 전에 막는다 |
| 응답 | 실패 이유는 둘로만 나눈다: "아이디 또는 비밀번호가 맞지 않습니다"(AD 실패·잠금 모두 같은 문구) / "사용 권한이 없는 계정입니다"(AD는 맞지만 미등록·퇴사·휴직) |

### A-3. 기록 (logging-review.md와 같은 원칙)

| 사건 | 감사 로그 | 앱 로그 |
|------|------|------|
| 로그인 성공 | `LOGIN` (detail 없음) | INFO |
| 로그인 실패 (AD 거부·잠금) | `LOGIN_FAILED` (`reason`: `BAD_CREDENTIALS`·`LOCKED`, 계정 이름만) | WARN |
| AD는 맞지만 미등록·재직 아님 | 기존 `DENIED` (`required: ACTIVE_USER`) | WARN |
| 로그아웃 | `LOGOUT` | INFO |

- 비밀번호·AD 오류 원문은 남기지 않는다. 클라이언트 IP는 감사 로그 `detail.ip`에만(개인정보 최소화, 보관 규정 확정 전까지).
- V20: 감사 로그 action에 `LOGIN`, `LOGIN_FAILED`, `LOGOUT` 추가.

### A-4. AD 설정 (운영 프로필)

```yaml
auth:
  mode: ldap                      # local 프로필은 무시 (X-Dev-User)
  ldap:
    domain: corp.example.internal # AD 도메인 (UPN = 계정@도메인)
    url: ldaps://ad1.corp.example.internal:636 ldaps://ad2.corp.example.internal:636
    root-dn: dc=corp,dc=example,dc=internal   # 비우면 도메인에서 계산
    match: username               # username: sAMAccountName = app_user.username / emp-no: AD employeeID = app_user.emp_no
  session-timeout: 60m
  lockout: { max-failures: 5, window: 10m, duration: 15m }
```

- AD 인증서가 사내 CA로 서명됐으면 Java 신뢰 저장소에 CA를 넣는다(배포 문서에 절차).
- `match`는 e-HR 조사 결과(`slice-ehr-db.md`: 사번↔AD 계정 확인 필요)에 따라 고른다. 둘 다 구현하고 기본은 `username`.

### A-5. 화면

- `/login`: 아이디·비밀번호·로그인 버튼, 오류 문구, 로그인 뒤 원래 가려던 주소(`?next=`, 같은 사이트 경로만)로.
- axios 응답 가로채기: `401`이면 `/login?next=현재경로`로. (local은 401이 나지 않는다)
- 사이드바 사용자 영역에 "로그아웃".
- 기존 "사용 권한이 없는 계정"(퇴사·휴직) 안내 화면은 그대로.

### A-6. 테스트

- 인증기는 인터페이스(`DirectoryAuthenticator`)로 두고, 테스트는 가짜 구현(정해진 계정·비밀번호)으로 로그인 API를 검사: 성공·세션 발급, 잘못된 비밀번호, 잠금(5회 → 6회째 거부 → 15분 뒤 해제, `Clock`), 미등록·퇴사 403, CSRF 없는 쓰기 403, 로그아웃 뒤 401, 감사 로그 3종.
- AD 실제 연결은 IT 계정이 나오면 개발 서버에서 수동 확인(체크리스트를 배포 문서에).

---

## B. 배포 구성 (D-2)

### B-1. 구성

```
[브라우저] ──HTTPS 443──▶ [nginx]  ├─ /            → 프론트 정적 파일 (dist/, SPA 대체 경로 index.html)
                                   └─ /api/**      → 백엔드 127.0.0.1:8080
[백엔드: java -jar projtrack.jar, systemd 서비스, 프로필 prod]
   ├─▶ PostgreSQL 17 (5432)          ├─▶ AD (LDAPS 636)
   ├─▶ e-HR MariaDB (조회 전용)       ├─▶ NAS (마운트 경로)
   └─▶ OnlyOffice 문서 서버 (선택)    (외부 인터넷으로 나가는 연결 없음)
```

- **Docker를 쓰지 않는다**(PD-6): 사내망에서 이미지 저장소 접근이 확실하지 않다. Java 21 + nginx + systemd만 있으면 된다. OnlyOffice는 IT가 설치(패키지 또는 이미지).
- nginx가 `X-Request-Id`를 `$request_id`로 만들어 넘기고 응답에도 붙인다(백엔드가 이어 쓴다, 32자 16진수라 허용 형식).
- 백엔드는 `server.forward-headers-strategy=native`로 프록시 뒤의 HTTPS를 인식(쿠키 `Secure`·링크).

### B-2. 만들 파일

| 파일 | 내용 |
|------|------|
| `backend/src/main/resources/application-prod.yaml` | 운영 프로필. 값은 **모두 환경 변수**(`${DB_URL}` 등), 비밀값 없음. (구현 때 템플릿 대신 jar에 넣었다: 쿠키 `Secure`·API 문서 끄기·시드 없음 같은 운영 기본값이 복사 실수 없이 적용되게) |
| `deploy/systemd/projtrack.service.example` | 실행 계정 `projtrack`, `EnvironmentFile=/etc/projtrack/projtrack.env`(root 600), 재시작 정책, 메모리 옵션 |
| `deploy/projtrack.env.example` | 넣어야 할 환경 변수 목록(값 비움): DB 두 계정, AD, NAS 루트, OnlyOffice, 로그, e-HR, 웹 주소 |
| `deploy/nginx/projtrack.conf.example` | HTTPS, HSTS, 보안 헤더, `/api` 프록시·시간 제한, SPA 대체 경로, 요청 ID, 업로드 크기 |
| `deploy/db/roles.sql.example` | DB 계정 두 개(PD-7)와 권한·기본 권한, `audit_log`에 TRUNCATE 없음 확인 쿼리 |
| `scripts/build-release.sh` | 테스트 포함 빌드(`./mvnw clean package`, `npm ci && npm run lint && npm run typecheck && npm test && npm run build`) → `release/projtrack-<버전>.tar.gz`(jar + dist + deploy 예시 + 체크섬) |
| `docs/ops/deploy.md` | 서버 준비, 첫 설치, 배포, 롤백, 백업·복구, 점검 체크리스트, AD·인증서 확인, 장애 시 볼 것(로그 위치·요청 ID) |

### B-3. DB 계정 분리 (PD-7)

| 계정 | 권한 | 쓰는 곳 |
|------|------|------|
| `projtrack_owner` | 스키마·테이블 소유(DDL) | Flyway만 (`spring.flyway.user/password`) |
| `projtrack_app` | `SELECT·INSERT·UPDATE·DELETE`, 시퀀스 사용. **TRUNCATE 없음**, 소유자 아님 → 트리거를 끌 수 없다 | 애플리케이션 연결 (`spring.datasource.*`) |

- 감사 로그 보호(V17 트리거)가 실제로 효력을 가지려면 앱 계정이 테이블 소유자가 아니어야 한다.
- 새 테이블에도 앱 권한이 붙도록 `ALTER DEFAULT PRIVILEGES FOR ROLE projtrack_owner ... GRANT ... TO projtrack_app`.

### B-4. 배포·롤백·백업 (PD-8)

- **배포**: 주 1회 정해진 시간. ① 백업(`pg_dump -Fc`) ② 서비스 중지 ③ jar·dist 교체(이전 버전 보관) ④ 시작(Flyway가 마이그레이션) ⑤ 점검(health, 로그인, 대시보드, 사업 홈, 로그에 ERROR 없음).
- **롤백**: Flyway는 되돌리기가 없다 → 마이그레이션이 있던 배포는 **백업 복원 + 이전 jar**, 없던 배포는 이전 jar만.
- **백업**: 매일 1회 전체, 30일 보관(정보보안 규정 확정 시 조정), **파일럿 전 복구 리허설 1회**. NAS 원본은 기존 NAS 백업 정책을 따른다(플랫폼은 링크만).
- **점검**: `/actuator/health`만 공개. 디스크(로그·백업), 로그 파일의 ERROR·WARN 건수, 관리자 콘솔(e-HR 동기화·감사 로그).

---

## C. IT에 요청할 것

| # | 항목 |
|------|------|
| 1 | AD: 도메인 이름, LDAPS 서버 주소(2대 이상), 사내 CA 인증서, 로그인 아이디 형식, **AD 계정 = e-HR 로그인 ID인지**(아니면 `employeeID`에 사번이 있는지). 사내 SSO(SAML·OIDC)가 있으면 그 정보 |
| 2 | 서버: Linux VM 1대(4 vCPU·8GB·디스크 100GB 이상 제안), Java 21, nginx, 도메인·TLS 인증서, 방화벽(사내 → 443, 서버 → AD 636·DB 5432·e-HR 3306·NAS·OnlyOffice) |
| 3 | DB: PostgreSQL 17 서버(또는 같은 VM), 계정 두 개(§B-3), 백업 저장 위치 |
| 4 | e-HR 조회 전용 계정 (`slice-ehr-db.md`) |
| 5 | NAS 마운트 경로와 서비스 계정 권한 |
| 6 | OnlyOffice 문서 서버 설치 가능 여부 (없으면 P-6대로 링크만) |

---

## D. 구현 순서

| 단계 | 내용 |
|------|------|
| D-1a | 잠금 규칙 `LoginThrottle`(순수, `Clock`) 테스트 먼저 → 구현 |
| D-1b | `DirectoryAuthenticator`(AD 구현 + 테스트용 가짜), `AuthController`(login·logout·config), 보안 체인(세션·CSRF·401, httpBasic 제거), V20 감사 action, 테스트(§A-6) |
| D-1c | 화면: `/login`, 401 가로채기, 로그아웃, MSW·테스트 |
| D-2a | `application-prod.yml.template`, `deploy/` 예시 4종, `scripts/build-release.sh` |
| D-2b | `docs/ops/deploy.md`, 프로필 prod로 로컬 기동 확인(가짜 AD 모드로 로그인까지), 문서(api.md 인증 절, features.md 로그인, CLAUDE.md 명령어·배포) |

예상 변경: 백엔드 새 파일 8개 안팎 + `SecurityConfig`·`application.yaml`, 프론트 새 화면 1개 + `axios-instance`·사이드바, 배포 파일 7개, 문서 5개.

## E. 확인할 결정 (추천안)

| ID | 질문 | 추천안 |
|------|------|------|
| PD-1 | AD 인증 구현 | **`spring-security-ldap`의 `ActiveDirectoryLdapAuthenticationProvider`** — 새 의존성(Spring Boot가 버전 관리, Maven Central). AD 오류 코드(잠김·만료·비밀번호 변경 필요)를 처리해 준다. 대안: JDK 기본 JNDI로 직접 바인드(의존성 없음, 직접 처리할 것이 많다) |
| PD-2 | AD 계정과 사용자 연결 | 기본 `sAMAccountName = app_user.username`, 설정으로 `employeeID = 사번` 방식도 지원. IT 회신으로 고른다 |
| PD-3 | AD 연결 암호화 | **LDAPS(636)만**. 평문 389는 설정해도 거부 |
| PD-4 | 로그인 기록·잠금 | 성공·실패·로그아웃 모두 감사 로그. 같은 계정 10분 5회 실패 → 15분 거부 |
| PD-5 | 세션 | 서버 세션, 유휴 60분, 쿠키 HttpOnly·Secure·SameSite=Lax, **CSRF 켬** |
| PD-6 | 배포 방식 | **jar + systemd + nginx** (Docker 없음). OnlyOffice만 별도 설치 |
| PD-7 | DB 계정 | **마이그레이션 계정과 실행 계정 분리**. 실행 계정은 TRUNCATE·소유권 없음 |
| PD-8 | 배포·롤백·백업 | 주 1회 배포, 배포 전 백업, 롤백 = 백업 복원 + 이전 jar. 매일 백업 30일 보관, 파일럿 전 복구 리허설 |
