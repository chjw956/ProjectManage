# 운영 배포 안내 (파일럿)

설계: `docs/plans/pilot-auth-deploy.md` §B (결정 PD-6~PD-8). 서버 1대에 **jar + systemd + nginx**로 올린다. Docker는 쓰지 않는다.

```
[브라우저] ──HTTPS 443──▶ nginx ─┬─ /       → /opt/projtrack/web (화면)
                                 └─ /api/   → 127.0.0.1:8080 (백엔드, systemd projtrack)
백엔드 ──▶ PostgreSQL 17 · AD(LDAPS 636) · e-HR(조회 전용) · NAS 마운트 · OnlyOffice(선택)
```

외부 인터넷으로 나가는 연결은 없다.

## 1. 서버 준비 (IT 요청, 계획서 §C)

| 항목 | 내용 |
|------|------|
| OS·패키지 | Linux, Java 21(JRE), nginx 1.25 이상, PostgreSQL 17 클라이언트(`pg_dump`·`psql`) |
| 사양 | 4 vCPU · 8GB · 디스크 100GB 이상 (로그 90일 + 백업 30일) |
| 방화벽 | 사내 → 443, 서버 → AD 636 · DB 5432 · e-HR 3306 · NAS · OnlyOffice |
| 인증서 | 웹 서버 TLS 인증서, AD LDAPS용 **사내 CA 인증서** |
| 계정 | 실행 계정 `projtrack`(로그인 셸 없음), NAS 마운트에 읽기·쓰기 |

## 2. 첫 설치

### 2-1. 디렉터리·계정

```bash
sudo useradd --system --home /opt/projtrack --shell /usr/sbin/nologin projtrack
sudo mkdir -p /opt/projtrack/{app,web,releases} /etc/projtrack /var/log/projtrack /var/backups/projtrack
sudo chown -R projtrack:projtrack /var/log/projtrack
```

### 2-2. 배포 묶음 풀기

개발 PC에서 `scripts/build-release.sh`로 만든 `projtrack-<버전>-<커밋>.tar.gz`를 서버로 옮긴다.

```bash
cd /opt/projtrack/releases && sudo tar xzf projtrack-0.5.0-abc1234.tar.gz
cd projtrack-0.5.0-abc1234 && shasum -a 256 -c SHA256SUMS      # 모두 OK
cat VERSION                                                     # 버전·커밋·마지막 마이그레이션
```

### 2-3. DB 계정 (결정 PD-7)

`deploy/db/roles.sql.example`을 PostgreSQL 관리자로 실행한다. 비밀번호는 실행할 때 넣는다.

```bash
psql -U postgres -v owner_pw="'<소유자 비밀번호>'" -v app_pw="'<앱 비밀번호>'" -f deploy/db/roles.sql.example
```

- `projtrack_owner`: 테이블 소유, Flyway 마이그레이션만.
- `projtrack_app`: 앱 연결. 읽기·쓰기만 하고 소유자가 아니라 감사 로그 보호 트리거를 끌 수 없다.
- **첫 기동 뒤** 파일 아래쪽의 `REVOKE … ON audit_log`와 확인 쿼리 두 개(0행)를 실행한다.
- 파일럿 지표를 집계할 때만 맨 아래 `projtrack_readonly`(지표 SQL이 읽는 10개 테이블 SELECT만, 읽기 전용 트랜잭션 기본) 블록을 실행한다. 감사 로그는 볼 수 없다. 파일럿이 끝나면 `DROP ROLE`. 지표 SQL: `docs/plans/pilot-metrics.sql`.

### 2-4. 환경 변수

```bash
sudo install -o root -g root -m 600 deploy/projtrack.env.example /etc/projtrack/projtrack.env
sudoedit /etc/projtrack/projtrack.env
```

| 변수 | 값 |
|------|------|
| `WEB_BASE_URL` | `https://projtrack.<사내 도메인>` (끝 `/` 없이) |
| `DB_*` | §2-3의 두 계정 |
| `AUTH_LDAP_DOMAIN`·`AUTH_LDAP_URL` | IT 회신. 주소는 **`ldaps://`만** (평문 `ldap://`이면 시작하지 않는다) |
| `AUTH_LDAP_MATCH` | AD 계정 = e-HR 로그인 ID면 `username`, AD `employeeID`에 사번이 있으면 `emp-no` |
| `NAS_ALLOWED_ROOTS` | NAS 마운트 경로 (쉼표로 여러 개) |
| `EHR_DB_*` | e-HR 조회 전용 계정. `EHR_SYNC_ENABLED`는 dry-run 확인 뒤 `true` |
| `ONLYOFFICE_*` | 문서 서버가 없으면 비운다 (파일럿 P-6: 링크만) |
| `DOCQA_*` | 증적 챗봇. 처음에는 `DOCQA_ENABLED=false`, 켜는 순서는 §9 |
| `WA_*` | 법인카드(WA) 연동. 지금은 `WA_CLIENT=none`·`WA_SYNC_ENABLED=false` 그대로 (`fake`는 개발용). 실제 연결은 IT 회신 뒤 (`plans/slice-wa.md` WA-d). 증적 기안 `WA_DRAFT_URL`(그룹웨어 기안 API, 비우면 HTML 복사 방식만)·`WA_DRAFT_ORIGIN_ID`(기본 2897)·`WA_DRAFT_TEMPLATE_DIR`(양식 교체)은 WA를 켤 때 함께 정한다. 브라우저가 그룹웨어를 직접 부르므로 그룹웨어 쪽 CORS 허용이 필요하다(it-request L-4 ⑩) |

값이 없는 필수 변수(`WEB_BASE_URL`·`DB_*`·`NAS_ALLOWED_ROOTS`)가 있으면 서버가 시작하지 않고 로그에 변수 이름이 나온다.

### 2-5. AD 인증서 신뢰

LDAPS는 사내 CA 인증서를 신뢰해야 연결된다. JDK 기본 저장소를 복사해 사내 CA를 더한다.

```bash
sudo cp "$(dirname $(dirname $(readlink -f $(which java))))/lib/security/cacerts" /etc/projtrack/truststore.p12
sudo keytool -importcert -noprompt -alias corp-ca -file corp-ca.crt \
     -keystore /etc/projtrack/truststore.p12 -storepass changeit
sudo chown root:projtrack /etc/projtrack/truststore.p12 && sudo chmod 640 /etc/projtrack/truststore.p12
```

저장소 비밀번호를 바꿨으면 `JAVA_OPTS`의 `trustStorePassword`도 맞춘다.

### 2-6. 서비스·nginx

```bash
sudo cp deploy/systemd/projtrack.service.example /etc/systemd/system/projtrack.service
sudo cp deploy/nginx/projtrack.conf.example /etc/nginx/conf.d/projtrack.conf   # server_name·인증서 경로 수정
sudo cp app/projtrack.jar /opt/projtrack/app/ && sudo cp -R web/. /opt/projtrack/web/
sudo systemctl daemon-reload && sudo systemctl enable --now projtrack
sudo nginx -t && sudo systemctl reload nginx
```

첫 기동에서 Flyway가 V1부터 마지막 마이그레이션까지 만든다(시드·가상 데이터는 넣지 않는다).

### 2-7. 첫 데이터 (사용자·관리자)

로그인하려면 e-HR에서 동기화된 재직자여야 하고, 관리자 콘솔은 SYS_ADMIN만 들어간다. 처음에는 둘 다 없으므로 아래 순서로 한다.

1. **e-HR 첫 동기화**: `/etc/projtrack/projtrack.env`에 `EHR_SYNC_ENABLED=true`와, 바로 돌리려면 몇 분 뒤 시각으로 `EHR_SYNC_CRON=0 40 14 * * *`(초 분 시 …)를 넣고 재시작한다. 첫 실행에도 안전장치(빈 목록·건수 급감·대량 회수·검증 오류)가 동작하고, 결과는 로그 `e-HR 동기화`와 `ehr_sync_run` 테이블에서 본다. 확인 뒤 `EHR_SYNC_CRON` 줄은 지운다(기본 매일 02:00).
2. **첫 SYS_ADMIN 지정** (소유자 계정으로 한 번):
   ```sql
   INSERT INTO app_user_role (user_id, role, created_by, updated_by)
   SELECT user_id, 'SYS_ADMIN', 'deploy', 'deploy' FROM app_user WHERE username = '<담당자 계정>';
   ```
3. 그 뒤로는 관리자 콘솔에서: PMO 지정("사용자·역할", 감사 로그 남음), e-HR 동기화 dry-run·수동 실행.
4. 파일럿 사업은 PM이 직접 등록한다 (사업 템플릿 사용 가능).

## 3. 배포 묶음 만들기 (개발 PC)

```bash
scripts/build-release.sh          # 커밋된 상태에서. Docker(테스트용 DB)가 떠 있어야 한다
# → release/projtrack-<버전>-<커밋>.tar.gz
```

백엔드·화면 테스트와 lint·typecheck를 모두 통과해야 묶음이 만들어진다. 테스트를 건너뛰는 옵션은 없다.

빌드 PC: Java 21, Docker, **Node 24 LTS**(vitest 5 지원 범위: 22.12 이상의 22, 24, 26 이상. 홀수 버전 25는 설치 때 경고가 난다).

## 4. 정기 배포 (주 1회, 결정 PD-8)

```bash
REL=projtrack-0.6.0-def5678
cd /opt/projtrack/releases && tar xzf $REL.tar.gz && (cd $REL && shasum -a 256 -c SHA256SUMS)

# ① 백업
sudo -u postgres pg_dump -Fc projtrack > /var/backups/projtrack/before-$REL.dump
# ② 중지
sudo systemctl stop projtrack
# ③ 교체 (이전 버전 보관)
sudo mv /opt/projtrack/app/projtrack.jar /opt/projtrack/app/projtrack.jar.prev
sudo rm -rf /opt/projtrack/web.prev && sudo mv /opt/projtrack/web /opt/projtrack/web.prev
sudo cp $REL/app/projtrack.jar /opt/projtrack/app/ && sudo mkdir /opt/projtrack/web && sudo cp -R $REL/web/. /opt/projtrack/web/
# ④ 시작 (Flyway가 새 마이그레이션 적용)
sudo systemctl start projtrack && journalctl -u projtrack -f       # "Started ProjtrackApplication" 확인
```

⑤ 점검 (§6 체크리스트).

## 5. 롤백

Flyway는 마이그레이션을 되돌리지 않는다. `VERSION`의 `migrations`를 이전 배포와 비교한다.

| 이번 배포에 새 마이그레이션 | 롤백 |
|------|------|
| 없음 | 이전 jar·화면으로 바꾸고 재시작 |
| 있음 | 서비스 중지 → **배포 전 백업 복원** → 이전 jar·화면 → 재시작. 배포 뒤 입력된 데이터는 사라지므로 사용자에게 알린다 |

```bash
sudo systemctl stop projtrack
sudo mv /opt/projtrack/app/projtrack.jar.prev /opt/projtrack/app/projtrack.jar
sudo rm -rf /opt/projtrack/web && sudo mv /opt/projtrack/web.prev /opt/projtrack/web
# 마이그레이션이 있었으면:
sudo -u postgres dropdb projtrack && sudo -u postgres createdb -O projtrack_owner projtrack
sudo -u postgres pg_restore -d projtrack /var/backups/projtrack/before-$REL.dump
sudo systemctl start projtrack
```

## 6. 점검 체크리스트

배포 뒤와 매주 한 번.

- [ ] `curl -s http://127.0.0.1:8080/actuator/health` → `{"status":"UP"}`
- [ ] 브라우저: 로그인 → 대시보드 → 사업 홈 → 로그아웃
- [ ] 틀린 비밀번호 → "아이디 또는 비밀번호가 맞지 않습니다." (AD 연결 정상), "인증 서버에 연결할 수 없습니다"면 §7
- [ ] 로그에 ERROR 없음: `grep -c ' ERROR ' /var/log/projtrack/projtrack.log`
- [ ] 관리자 콘솔(SYS_ADMIN): e-HR 동기화 최근 실행 `SUCCESS`, 감사 로그에 `LOGIN` 기록
- [ ] 디스크: `df -h /var/log /var/backups`
- [ ] (증적 챗봇을 켰으면) 관리자 콘솔 → 연동 → 문서 색인: 대기가 줄고 실패가 늘지 않는지

## 7. 장애 때 볼 것

| 증상 | 볼 곳 |
|------|------|
| 서버가 안 뜸 | `journalctl -u projtrack -n 200` — 빠진 환경 변수 이름, DB 연결, `auth.ldap.url은 ldaps:// 만` |
| 로그인 "인증 서버에 연결할 수 없습니다" | 로그 `로그인: 인증 서버 연결 실패` — 방화벽 636, 인증서 신뢰(§2-5), `AUTH_LDAP_URL` |
| 로그인 "사용 권한이 없는 계정입니다" | 그 사람이 e-HR 재직자로 동기화됐는지, `AUTH_LDAP_MATCH`가 맞는지. 감사 로그 `DENIED` |
| 사용자가 오류를 봄 | 화면 오류의 **요청 ID**(응답 헤더 `X-Request-Id`)로 `grep <요청ID> /var/log/projtrack/projtrack.log` (nginx 로그와 같은 값) |
| 502 Bad Gateway | 백엔드가 꺼졌거나 시작 중. `systemctl status projtrack` |
| 챗봇 색인이 멈춤·느림 | 로그 `docqa`(파일 경로 없이 사업 ID·건수), 관리자 콘솔 → 연동 → 문서 색인의 대기·실패. PM 화면의 "실패·건너뜀 목록"에 이유 |

## 8. 보관 기간과 백업

보관 기간은 **제안치로 운영**한다 (정보보안 확인 요청: `docs/ops/it-request.md` §3). 규정이 오면 설정만 바꾼다.

| 대상 | 제안치 | 설정 |
|------|------|------|
| 감사 로그 (DB `audit_log`) | 1년 이상, 파일럿 중 삭제 없음 | DB가 수정·삭제를 막는다. 정리 절차는 규정 확정 뒤 |
| 앱 로그 파일 | 90일 | `LOG_MAX_HISTORY=90` |
| nginx 접근·오류 로그 | 90일 | `/etc/logrotate.d/nginx`의 `daily`, `rotate 90` |
| DB 전체 백업 | 매일, 30일 | 아래 cron. **문서 색인 데이터는 뺀다**(결정 X-1) |
| 배포 전 백업 | 최근 4회 | §4 ①의 `before-*.dump`, 오래된 것부터 지운다 |
| 알림 발송 기록 | 90일 | `NOTIFY_RETENTION_DAYS=90` (자동 정리) |

- 매일 1회 전체 백업, 30일 보관.
  ```cron
  # /etc/cron.d/projtrack-backup
  30 3 * * * postgres pg_dump -Fc --exclude-table-data='doc_index_*' projtrack > /var/backups/projtrack/daily-$(date +\%F).dump && find /var/backups/projtrack -name 'daily-*.dump' -mtime +30 -delete
  ```
- **문서 색인(`doc_index_file`·`doc_index_chunk`)은 데이터를 백업하지 않는다**(구조는 들어간다). 원본 NAS에서 언제든 다시 만들 수 있는 파생 데이터이고, 백업 파일에 문서 본문이 남지 않게 하려는 것이다(it-request L-5 권장안). 복원하면 색인이 비어 있고, 다음 새벽 04:00 훑기(또는 PM의 "다시 색인")가 다시 채운다. L-5 회신이 "백업 포함"이면 `--exclude-table-data` 옵션만 지운다.
- 배포 전 백업(§4 ①)도 같은 옵션을 써도 된다. 롤백 뒤 색인은 다시 만든다.
- **파일럿 전 복구 리허설 1회**: 백업을 다른 이름의 DB에 `pg_restore`하고 사업 수·감사 로그 건수를 비교한다.
- NAS 원본은 기존 NAS 백업 정책을 따른다(플랫폼은 링크만 저장).
- 로그는 `/var/log/projtrack`에 90일 (`LOG_MAX_HISTORY`).

## 9. 증적 챗봇 켜기

증적 챗봇(설계 `docs/plans/slice-evidence-qa.md`)은 **기본 꺼짐**이다. 사업 폴더 파일 본문을 DB에 색인하므로 아래 순서로 켠다.

1. **정보보안 회신 확인**: 본문 색인 허용·백업 포함 여부 (`docs/ops/it-request.md` L-5). 허용되지 않으면 켜지 않는다.
2. **첫 색인 미리보기**: 시스템 관리자가 관리자 콘솔 → 연동 → 문서 색인 → "첫 색인 미리보기". 사업별 파일 수·지원 형식·큰 파일·상한 초과와 전체 크기만 센다(본문을 읽지 않음, 꺼져 있어도 된다). 색인 대상 크기가 수십 GB이거나 상한(사업당 5,000개) 초과가 많으면 대상 폴더를 줄인 뒤 켠다.
3. **켜기**: `/etc/projtrack/projtrack.env`에서 `DOCQA_ENABLED=true` → `sudo systemctl restart projtrack`. 켜면 사업 메뉴에 "증적 챗봇"이 보이고, 기밀·보관 사업을 뺀 모든 사업의 폴더를 훑기 시작한다.
4. **첫 색인 지켜보기**: 문서 색인 카드의 대기가 0으로 줄 때까지 CPU·메모리(`top`, `journalctl -u projtrack`)를 본다. 무거우면 `DOCQA_INDEX_WORKERS=1`로 줄이고 재시작한다(대기열은 이어서 처리된다). 실패는 PM 화면 "실패·건너뜀 목록"에 이유가 있다.
5. **파일럿**: 첫 주는 끄고 기본 기록이 쌓이는지 먼저 본다(결정 Q-10). 예산 금액이 적힌 폴더는 PM이 증적 파일에서 "예산 자료로 표시"한다.

**끄기·지우기**

- 끄기: `DOCQA_ENABLED=false` → 재시작. 메뉴가 사라지고 묻기·색인이 멈춘다. 색인 데이터는 남는다.
- 색인 지우기(정보보안 요청 등): 끈 뒤 **소유자 계정**으로 `TRUNCATE doc_index_chunk, doc_index_file;` (앱 계정은 TRUNCATE 권한이 없다, §2-3). 다시 켜면 처음부터 색인한다.
- 사업을 기밀로 바꾸면 그 사업 색인은 즉시 지워진다(따로 할 일 없음).
