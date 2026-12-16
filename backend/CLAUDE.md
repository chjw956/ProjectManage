# backend — Spring Boot API

## 스택

- Java 21, **Spring Boot 4.1.x**, **Maven** (`pom.xml`, Maven Wrapper `mvnw`)
  - Gradle을 쓰지 않는다. `build.gradle`, `gradlew`를 만들지 않는다. (사내망에서 Gradle 배포 서버 접속 불가)
  - 의존성은 `pom.xml`에 추가한다. Spring Boot가 버전을 관리하는 라이브러리(parent BOM)는 `<version>`을 적지 않는다. BOM 밖 라이브러리(springdoc 등)만 버전을 명시하고, 버전 값은 `<properties>`에 모은다.
  - 새 의존성을 추가하기 전에 사용자에게 먼저 알린다. 사내망에서 Maven Central 외 저장소는 접속이 안 될 수 있다.
  - Boot 4 기준으로 작성한다. Boot 3 시절 예제(블로그·Stack Overflow)를 그대로 옮기지 않는다.
  - JSON은 Jackson 3 (`tools.jackson.*` 패키지). `com.fasterxml.jackson.databind`를 import하지 않는다.
  - 기능별 스타터가 모듈로 나뉘어 있다. 자동 설정이 안 잡히면 해당 `spring-boot-starter-*` 의존성부터 확인한다.
  - springdoc-openapi는 `springdoc-openapi-starter-webmvc-ui` 2.x를 쓴다 (Maven Central 최신 2.8.6, Boot 3/4 모두 지원). 3.x는 미출시.
- Spring Web, Spring Data JPA (+ QueryDSL 또는 JPQL), Flyway, PostgreSQL
- Spring Security (사내 AD/LDAP 로그인), springdoc-openapi
- 스케줄러: Spring `@Scheduled` (기한 알림, 미갱신 경고)
- 테스트: JUnit 5, AssertJ, Testcontainers(PostgreSQL)

## 패키지 구조 (도메인별)

```
com.example.projtrack
├─ common/        에러 처리(ProblemDetail), 페이징, 감사 필드, 공통 DTO
├─ auth/          AD 로그인, 사용자, 사업 단위 권한(AccessPolicy·ProjectAccessChecker), e-HR 동기화(auth/ehr)
├─ project/       사업, 참여자, 사업 홈 요약
├─ wbs/           공정·Task, 마일스톤, 간트 조회
├─ history/       타임라인 이벤트, 결정 로그, 이슈
├─ budget/        기준 이벤트, 집행 항목, 월별 소계·누계
├─ gov/           정부사업(협약), 의무 일정, 비목
├─ weekly/        주간 업데이트, 주간 보고서
├─ dashboard/     포트폴리오 집계
├─ notify/        스케줄러, 메일·메신저 발송
├─ docqa/         증적 챗봇: 본문 추출(extract)·토큰·문단(text)·색인 대기열(index)·본문 검색(search)·질문 해석(interpret)·규칙 응답(answer)·API(web)
├─ wa/            WA 법인카드 연동: WaClient(가짜·실제)·카드 등록·수집(sync)·거래(txn) (docs/plans/slice-wa.md)
└─ integration/   LLM 허브·회의록·그룹웨어용 API (/api/integration/v1/**)
```

각 도메인은 `controller / service / repository / domain / dto`로 나눈다.

## 코딩 규칙

- Controller → Service → Repository. 컨트롤러에 비즈니스 로직을 두지 않는다.
- 엔티티를 응답으로 노출하지 않는다. 요청·응답은 `record` DTO.
- 트랜잭션은 서비스 계층에서 관리하고, 조회는 `readOnly = true`.
- API 경로는 `/api/v1/projects/{projectId}/...`처럼 사업 하위 리소스로 둔다.
- **모든 서비스 메서드 시작 시 `ProjectAccessChecker`로 권한을 확인한다.** 컨트롤러 애노테이션만 믿지 않는다.
- 금액은 `BigDecimal`(원 단위)로 저장하고, 백만원 변환은 응답 DTO에서만 한다.
- 날짜는 `LocalDate`, 시각은 `OffsetDateTime`(Asia/Seoul). "오늘"은 주입 가능한 `Clock`에서 가져온다 (테스트용).
- 변경 이력이 필요한 수정은 `history-logging` 스킬의 규칙을 따른다.
- 계산 로직은 `*Calculator` 클래스(순수 함수)로 분리한다. `calc-rules` 스킬 참고.

## 연동 API (`integration` 패키지)

- 인증: 서비스 계정 토큰 + 요청 사용자 ID 헤더. **응답 범위는 요청 사용자의 권한으로 제한**한다.
- 조회: 사업 목록·상태, 사업 홈 요약, 타임라인(기간·유형 필터), 결정 로그, 의무 일정, 예산 집행률
- 등록: 주간 업데이트, 회의록 이벤트, 결재 완료 이벤트 (출처 = 자동)
- 응답에는 항상 원본 링크(사업 홈 URL, 문서 URL)를 포함해 LLM 답변의 근거로 쓰게 한다.

## 테스트

- Calculator: 순수 단위 테스트 (DB 없음)
- 리포지토리: `@DataJpaTest` + Testcontainers PostgreSQL (H2 금지)
- 컨트롤러: `@WebMvcTest`로 검증·응답 형태·권한 거부(403) 확인
- 권한 테스트 필수 케이스: 비참여자 조회, 기밀 사업 마스킹, 예산 금액 마스킹
  - 판정 규칙은 `AccessPolicyTest`(순수 단위)에, DB 연동은 `ProjectAccessCheckerTest`에 추가한다
  - 사용자·참여·로그인은 `support/AuthFixture`로 만든다 (가상 사용자, 이름에 접미사)
  - 권한과 무관한 업무 로직 테스트는 `@MockitoBean ProjectAccessChecker`로 검사를 끈다 (예: `TaskServiceTest`)
  - 예산 금액은 반드시 `BudgetAmountMasker`를 거쳐 응답한다
- local 프로필에서는 `X-Dev-User` 헤더로 시드 사용자(kminj·parkth·choisj·jungha·hanyr·lseoy)를 바꿔 권한을 확인한다. 다른 프로필에서는 무시된다
- Testcontainers는 **2.x**를 쓴다. Docker Desktop 29는 Docker API 1.44 이상만 허용하므로 1.x로 내리지 않는다.
  - artifactId: `testcontainers-junit-jupiter`, `testcontainers-postgresql` (1.x의 `junit-jupiter`, `postgresql`과 다름)
  - e-HR DB 조회 테스트(`JdbcEhrClientTest`)는 `testcontainers-mariadb`의 `org.testcontainers.mariadb.MariaDBContainer`로 가상 e-HR 스키마를 만든다
  - Spring Boot BOM이 1.x를 관리하므로 `pom.xml` `<properties>`에 `testcontainers.version`을 2.x 최신으로 명시한다.

## 로그 (docs/plans/logging-review.md)

- 세 층을 섞지 않는다: 업무 히스토리 = 타임라인(`HistoryRecorder`), 보안 추적 = 감사 로그(`AuditRecorder`), 장애 분석 = 앱 로그(SLF4J).
- 앱 로그 줄에는 MDC `reqId`·`user`가 자동으로 붙는다 (`RequestLogFilter`·`UserMdcFilter`). 로그 메시지에 **금액·토큰·본문·개인정보(사번 외)**를 넣지 않는다.
- 레벨: 거부·외부 연동 실패 WARN, 사용자 입력 오류 INFO, 예상 못 한 오류만 ERROR(스택 포함). 배치·스케줄러는 시작·결과 건수를 INFO로.
- 권한 거부는 `ProjectAccessChecker`가 감사 로그 `DENIED`를 남긴다. 판정만 필요하면 `check*`를 try/catch하지 말고 `is*`·`can*`(기록 없음)을 쓴다.
- `audit_log`는 추가만 된다 (V17 트리거). 테스트에서 지우거나 고치지 않는다.
- 운영 파일 로그: 환경 변수 `LOG_FILE`(경로), `LOG_MAX_HISTORY`(일, 기본 90).

## 알림 (docs/plans/slice-notify.md)

- 알림은 `NotificationService.send`로만 만든다. 메일·메신저 발송 대기(`notification_delivery`)는 그 안에서 같은 트랜잭션에 들어가고 커밋 뒤 `NotificationDispatcher`가 보낸다. 호출처에서 채널을 직접 부르지 않는다.
- 새 알림 유형을 만들면 `NotificationRouting.RULES`에 이름·기본값을 넣는다(없으면 바깥 채널로 안 나간다). V 마이그레이션의 `ck_notification_type`도 함께.
- 알림 메시지에 예산 금액을 넣지 않는다. 기밀 사업은 바깥 채널에서 사업명·메시지가 자동으로 빠진다.
- 채널 모드: `notify.channels.mail|messenger.mode` = `off`(운영 기본) / `log`(local 기본, 가짜 발송) / `smtp`(메일만, `SmtpMailChannel`). 모르는 모드는 시작 거부.
- SMTP 접속 정보는 `notify.mail.*`(환경 변수 `SMTP_HOST`·`SMTP_PORT`·`SMTP_USERNAME`·`SMTP_PASSWORD`·`NOTIFY_MAIL_FROM`, 로컬은 `application-local.yml`). 커밋하지 않는다
- local 프로필은 `notify.mail.allowed-recipients`(받는 사람 허용 목록) 없이 `smtp`를 켤 수 없다. 로컬 DB에 실제 직원 메일이 있을 수 있기 때문이다
- 커밋 뒤 발송은 `notifyExecutor` 스레드에서 한다. 발송 결과를 바로 확인하는 테스트는 `notify.dispatch.async=false`

## 로그인 (docs/plans/pilot-auth-deploy.md)

- `auth.mode` = `none`(기본, 로그인 503) / `ldap`(사내 AD, `ldaps://`만) / `fake`(개발·테스트, prod 프로필에서 시작 거부). local 프로필은 `X-Dev-User`라 로그인을 쓰지 않는다.
- 세션 쿠키 + CSRF(`XSRF-TOKEN` 쿠키 → `X-XSRF-TOKEN` 헤더). MockMvc로 쓰기 요청을 보내는 테스트는 `.with(csrf())`를 붙인다.
- 로그인 흐름 테스트는 `auth.mode=fake` + `auth.fake-users.계정=비밀번호` (`LoginApiTest`). 실제 AD 연결은 개발 서버에서 수동 확인.
- 로그인 화면을 로컬에서 보려면 local 프로필 대신 가짜 로그인으로 띄운다 (시드 사용자만 로그인된다. 비밀번호는 명령에 적은 값, 가짜 모드 전용):
  ```bash
  ./mvnw spring-boot:run -Dspring-boot.run.arguments="--auth.mode=fake --auth.fake-users.kminj=test1234 --auth.fake-users.yoonsj=test1234 --auth.fake-users.kangdy=test1234 --spring.flyway.locations=classpath:db/migration,classpath:db/seed"
  ```
  kminj = PM, yoonsj = PMO, kangdy = SYS_ADMIN(관리자 콘솔 감사 로그에서 LOGIN 기록 확인). `spring.flyway.locations`에 시드를 넣어야 이미 적용된 시드 기록과 맞는다. 끝나면 local 프로필로 다시 띄운다.

## 명령어

- 실행: `./mvnw spring-boot:run -Dspring-boot.run.profiles=local` (`backend/`에서 실행. `mvnw`는 루트에 없다)
  - Spring Boot는 `compose.yaml` 서비스가 **하나라도** 떠 있으면 나머지를 띄우지 않는다 (`There are already Docker Compose services running, skipping startup`). OnlyOffice만 떠 있으면 postgres가 안 떠서 `localhost:5432 연결 거부`가 난다 → `docker compose up -d`로 전부 띄우거나, 아무것도 띄우지 않은 상태에서 실행한다
- 테스트: `./mvnw test` (특정 클래스만: `./mvnw test -Dtest=PaymentCalculatorTest`)
- 빌드: `./mvnw clean package` (테스트 건너뛰기 금지: `-DskipTests`를 쓰지 않는다)
- Windows PowerShell에서는 `./mvnw` 대신 `.\mvnw.cmd`
- OnlyOffice JWT: `backend/.env`에 `ONLYOFFICE_JWT_SECRET`(32자 이상), `application-local.yml`에 같은 값의 `onlyoffice.jwt-secret`. 둘 다 커밋하지 않는다
- e-HR 연동 (`auth/ehr`, 설계 `docs/plans/slice-ehr-db.md`)
  - `ehr.client`: `none`(기본, 끔) / `fake`(local·테스트, `FakeEhrClient`) / `db`(사내 e-HR MariaDB, `JdbcEhrClient`)
  - `client=db` 접속 정보는 환경변수 `EHR_DB_URL`(`jdbc:mariadb://…/hub-portal?characterEncoding=utf8mb4`)·`EHR_DB_USER`·`EHR_DB_PASSWORD`로만 준다. 커밋하지 않는다. **조회 전용 계정만** 쓴다 (`root` 금지)
  - 조회 SQL(`ehr.db.employee-query`·`dept-query`)은 `application.yaml`에 있고, **컬럼 별칭이 코드와의 계약**이다. 비밀번호 해시·연락처·생년월일·성별은 SELECT하지 않는다
  - 재직상태 매핑 `ehr.mapping.status`에 없는 코드가 오면 회차 전체가 `ABORTED`가 된다. 새 코드는 매핑에 추가한 뒤 다시 실행한다
  - 스케줄은 `ehr.sync.enabled`·`ehr.sync.cron`(기본 02:00), 스테이징 보관은 `ehr.staging.keep-runs`(기본 7회차), 안전장치·검증 한도는 `ehr.sync.abort-if-*`
  - 실제 DB를 붙이거나 설정을 바꾼 뒤에는 먼저 `POST /api/v1/admin/ehr-sync?dryRun=true`(SYS_ADMIN)로 예정 건수를 확인한다
  - 동기화는 전역 역할(`app_user_role`)을 바꾸지 않는다
  - 사람 = 이메일 (결정 E-14, `docs/decisions/E-14-email-identity.md`): 같은 이메일의 행은 `EhrPerson` 하나로 묶고, 사번마다 `app_user_affiliation`(본사 `HQ`·자회사 `SUB`, 접두어 `ehr.mapping.subsidiary-emp-no-prefixes`). 소관 팀장 판정은 `UserContext.headOfDeptCodes`(재직 중인 소속 전체)
- 프록시·미러 설정이 필요하면 `~/.m2/settings.xml`에 둔다 (레포에 커밋하지 않음)
- OpenAPI: 실행 후 `http://localhost:8080/v3/api-docs`
