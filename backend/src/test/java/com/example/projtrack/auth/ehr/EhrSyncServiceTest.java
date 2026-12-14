package com.example.projtrack.auth.ehr;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.domain.AppUserAffiliation;
import com.example.projtrack.auth.domain.AppUserRole;
import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.auth.repository.AppUserRoleRepository;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.domain.ProjectMember;
import com.example.projtrack.project.repository.ProjectMemberRepository;
import com.example.projtrack.project.repository.ProjectRepository;
import com.example.projtrack.support.AuthFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.example.projtrack.auth.ehr.EmploymentStatus.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * e-HR 동기화 (docs/plans/slice-auth-ehr.md §4, §6.5).
 * 사용자 단위로 커밋하므로 테스트 트랜잭션을 쓰지 않는다. 사번·계정은 테스트마다 고유하게 만든다.
 */
@SpringBootTest(properties = {
    "ehr.client=fake",
    "ehr.sync.enabled=false",
    "ehr.sync.abort-if-revoke-over=3",
    "ehr.sync.abort-if-revoke-ratio=0.0",
    "ehr.sync.abort-if-shrink-ratio=0.3",
    "ehr.staging.keep-runs=3"
})
@Import(TestcontainersConfiguration.class)
class EhrSyncServiceTest {

    @Autowired EhrSyncService sync;
    @Autowired EhrSyncAdminService admin;
    @Autowired FakeEhrClient fake;
    @Autowired AppUserRepository userRepo;
    @Autowired com.example.projtrack.auth.repository.AppUserAffiliationRepository affiliationRepo;
    @Autowired AppUserRoleRepository roleRepo;
    @Autowired ProjectRepository projectRepo;
    @Autowired ProjectMemberRepository memberRepo;
    @Autowired ProjectAccessChecker checker;
    @Autowired JdbcTemplate jdbc;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean EhrSyncRunRepository runRepoSpy;
    @Autowired Clock clock;

    String tag;
    LocalDate today;

    @BeforeEach
    void setUp() {
        fake.reset();
        // 안전장치(직전 성공 대비 급감) 판정이 테스트끼리 섞이지 않게 실행 이력을 비운다
        clearRuns();
        tag = UUID.randomUUID().toString().substring(0, 6);
        today = LocalDate.now(clock);
    }

    @AfterEach
    void tearDown() {
        AuthFixture.logout();
        fake.reset();
    }

    // =========================================================================
    // 기본 반영
    // =========================================================================

    @Test
    @DisplayName("신규 사번 → app_user 생성, 참여 권한은 없음")
    void createsUser() {
        fake.put(emp("N1", "신규", "D100", false, ACTIVE));

        var r = sync.sync();

        assertThat(r.status()).isEqualTo("SUCCESS");
        assertThat(r.createdCount()).isEqualTo(1);
        AppUser u = userRepo.findByEmpNo(no("N1")).orElseThrow();
        assertThat(u.getUsername()).isEqualTo(login("N1"));
        assertThat(u.getDeptCode()).isEqualTo("D100");
        assertThat(u.getEhrSyncedAt()).isNotNull();
        assertThat(memberRepo.findActiveByUserId(u.getUserId(), today)).isEmpty();
        assertThat(changeTypes(u)).containsExactly("CREATED");
    }

    @Test
    @DisplayName("loginId로 사번 없는 기존 계정에 연결")
    void linksExistingAccountByLoginId() {
        AppUser existing = AuthFixture.newUser("legacy", "D100", false, "ACTIVE");
        existing = userRepo.save(existing);
        fake.put(new EhrEmployee(no("L1"), existing.getUsername(), "레거시", null, "D100", "부서",
            "선임", null, false, ACTIVE));

        var r = sync.sync();

        assertThat(r.createdCount()).isZero();
        assertThat(userRepo.findById(existing.getUserId()).orElseThrow().getEmpNo()).isEqualTo(no("L1"));
    }

    @Test
    @DisplayName("이름·직급만 변경 → 갱신 + PROFILE_CHANGED, 권한·알림 변화 없음")
    void profileOnly() {
        AppUser u = syncedUser("P1", "D100", false);
        Project p = project("D100");
        member(p, u, "MEMBER");
        fake.update(no("P1"), e -> withRank(e, "수석"));

        var r = sync.sync();

        assertThat(r.updatedCount()).isEqualTo(1);
        assertThat(r.revokedCount()).isZero();
        assertThat(changeTypes(u)).contains("PROFILE_CHANGED").doesNotContain("DEPT_CHANGED", "STATUS_CHANGED");
        assertThat(memberRepo.findActiveByUserId(u.getUserId(), today)).hasSize(1);
        assertThat(notifications(p)).isEmpty();
    }

    @Test
    @DisplayName("같은 스냅샷으로 두 번 실행 → 두 번째는 변경 0건 (멱등)")
    void idempotent() {
        fake.put(emp("I1", "멱등", "D100", false, ACTIVE));
        sync.sync();

        var second = sync.sync();

        assertThat(second.createdCount()).isZero();
        assertThat(second.updatedCount()).isZero();
        assertThat(second.revokedCount()).isZero();
    }

    @Test
    @DisplayName("e-HR 목록에 없는 기존 사용자 → 바꾸지 않고 '미매칭' 기록")
    void unmatched() {
        AppUser local = userRepo.save(AuthFixture.newUser("local-only", "D100", false, "ACTIVE"));
        fake.put(emp("U1", "다른사람", "D100", false, ACTIVE));

        var r = sync.sync();

        assertThat(r.message()).contains("미매칭");
        assertThat(userRepo.findById(local.getUserId()).orElseThrow().getEmploymentStatus()).isEqualTo("ACTIVE");
    }

    // =========================================================================
    // 퇴사·휴직 → 권한 회수
    // =========================================================================

    @Test
    @DisplayName("퇴사 → 모든 활성 참여 left_at=오늘, 사업마다 MEMBER_CHANGED(AUTO, 사유) 1건, 종료된 참여는 그대로")
    void retireRevokes() {
        AppUser u = syncedUser("R1", "D300", false);
        Project p1 = project("D100");
        Project p2 = project("D100");
        Project old = project("D100");
        AppUser otherPm = syncedUser("R1PM", "D100", false);
        member(p1, u, "MEMBER");
        member(p2, u, "PM");
        member(p2, otherPm, "PM");
        LocalDate pastLeft = LocalDate.of(2020, 1, 1);
        ProjectMember ended = member(old, u, "MEMBER", pastLeft);
        fake.update(no("R1"), e -> withStatus(e, RETIRED));

        var r = sync.sync();

        assertThat(r.revokedCount()).isEqualTo(1);
        assertThat(memberRepo.findActiveByUserId(u.getUserId(), today)).isEmpty();
        assertThat(memberRepo.findByProjectProjectIdAndUserId(p1.getProjectId(), u.getUserId()))
            .extracting(ProjectMember::getLeftAt).containsExactly(today);
        assertThat(memberRepo.findById(ended.getMemberId()).orElseThrow().getLeftAt()).isEqualTo(pastLeft);

        for (Project p : List.of(p1, p2)) {
            List<Map<String, Object>> ev = memberEvents(p);
            assertThat(ev).singleElement().satisfies(e -> {
                assertThat(e.get("source")).isEqualTo("AUTO");
                assertThat((String) e.get("reason")).isEqualTo("e-HR 재직상태 변경: ACTIVE → RETIRED");
                assertThat((String) e.get("summary")).contains("참여 종료").contains("퇴사");
            });
        }
        assertThat(memberEvents(old)).isEmpty();
        // 다른 PM이 남아 있으므로 PM_REVOKED 없음
        assertThat(notifications(p2)).isEmpty();
        // 회수 후 실제로 권한이 없다
        AuthFixture.loginAs(u);
        assertThatThrownBy(() -> checker.checkRead(p1.getProjectId())).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("휴직 → 퇴사와 같이 회수 (요약에 '휴직')")
    void leaveRevokes() {
        AppUser u = syncedUser("V1", "D300", false);
        Project p = project("D100");
        member(p, u, "MEMBER");
        fake.update(no("V1"), e -> withStatus(e, LEAVE));

        sync.sync();

        assertThat(memberRepo.findActiveByUserId(u.getUserId(), today)).isEmpty();
        assertThat(memberEvents(p)).singleElement()
            .satisfies(e -> assertThat((String) e.get("summary")).contains("휴직"));
    }

    @Test
    @DisplayName("복직(LEAVE → ACTIVE) → 참여를 자동으로 되살리지 않음 (D4)")
    void returnFromLeaveDoesNotRestore() {
        AppUser u = syncedUser("B1", "D300", false);
        Project p = project("D100");
        member(p, u, "MEMBER");
        fake.update(no("B1"), e -> withStatus(e, LEAVE));
        sync.sync();

        fake.update(no("B1"), e -> withStatus(e, ACTIVE));
        var r = sync.sync();

        assertThat(r.revokedCount()).isZero();
        assertThat(userRepo.findById(u.getUserId()).orElseThrow().getEmploymentStatus()).isEqualTo("ACTIVE");
        assertThat(memberRepo.findActiveByUserId(u.getUserId(), today)).isEmpty();
    }

    @Test
    @DisplayName("유일한 PM 퇴사 → 주관 부서 팀장에게 PM_REVOKED")
    void solePmRetired_notifiesDeptHead() {
        String dept = "DH" + tag;
        AppUser pm = syncedUser("S1", dept, false);
        AppUser head = syncedUser("S1H", dept, true);
        Project p = project(dept);
        member(p, pm, "PM");
        fake.update(no("S1"), e -> withStatus(e, RETIRED));

        sync.sync();

        assertThat(notifications(p)).singleElement().satisfies(n -> {
            assertThat(n.get("type")).isEqualTo("PM_REVOKED");
            assertThat(((Number) n.get("recipient_id")).longValue()).isEqualTo(head.getUserId());
        });
    }

    @Test
    @DisplayName("유일한 PM 퇴사 + 주관 부서 팀장 없음 → PMO에게")
    void solePmRetired_noHead_notifiesPmo() {
        AppUser pm = syncedUser("S2", "D300", false);
        AppUser adminUser = syncedUser("S2A", "D900", false);
        roleRepo.save(new AppUserRole(adminUser.getUserId(), "PMO"));
        Project p = project("NOHEAD" + tag);
        member(p, pm, "PM");
        fake.update(no("S2"), e -> withStatus(e, RETIRED));

        sync.sync();

        assertThat(notifications(p)).extracting(n -> ((Number) n.get("recipient_id")).longValue())
            .contains(adminUser.getUserId());
    }

    // =========================================================================
    // 부서 이동 → 알림 (권한 유지)
    // =========================================================================

    @Test
    @DisplayName("참여자 부서 이동 → 사업 PM에게 알림, 권한·타임라인 그대로")
    void deptChange_notifiesPm() {
        AppUser pm = syncedUser("D1PM", "D100", false);
        AppUser mover = syncedUser("D1", "D300", false);
        Project p = project("D100");
        member(p, pm, "PM");
        member(p, mover, "MEMBER");
        fake.update(no("D1"), e -> withDept(e, "D400", "품질팀"));

        var r = sync.sync();

        assertThat(r.deptChangedCount()).isEqualTo(1);
        assertThat(notifications(p)).singleElement().satisfies(n -> {
            assertThat(n.get("type")).isEqualTo("MEMBER_DEPT_CHANGED");
            assertThat(((Number) n.get("recipient_id")).longValue()).isEqualTo(pm.getUserId());
            assertThat((String) n.get("message")).contains("→ 품질팀").contains("권한은 유지");
        });
        assertThat(memberRepo.findActiveByUserId(mover.getUserId(), today)).hasSize(1);
        assertThat(memberEvents(p)).isEmpty();
        assertThat(changeTypes(mover)).contains("DEPT_CHANGED");
    }

    @Test
    @DisplayName("PM 본인 부서 이동 → 주관 부서 팀장에게 알림")
    void pmDeptChange_notifiesHead() {
        String dept = "PH" + tag;
        AppUser pm = syncedUser("D2", dept, false);
        AppUser head = syncedUser("D2H", dept, true);
        Project p = project(dept);
        member(p, pm, "PM");
        fake.update(no("D2"), e -> withDept(e, "D400", "품질팀"));

        sync.sync();

        assertThat(notifications(p)).singleElement()
            .satisfies(n -> assertThat(((Number) n.get("recipient_id")).longValue()).isEqualTo(head.getUserId()));
        assertThat(memberRepo.findActiveByUserId(pm.getUserId(), today)).hasSize(1);
    }

    // =========================================================================
    // 안전장치·장애
    // =========================================================================

    @Test
    @DisplayName("안전장치: 사원 목록이 비어 있음 → ABORTED, 변경 없음")
    void abortOnEmpty() {
        AppUser u = syncedUser("E1", "D100", false);
        fake.reset();

        var r = sync.sync();

        assertThat(r.status()).isEqualTo("ABORTED");
        assertThat(userRepo.findById(u.getUserId()).orElseThrow().getEmploymentStatus()).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("안전장치: 직전 성공 대비 30% 이상 감소 → ABORTED")
    void abortOnShrink() {
        for (int i = 0; i < 10; i++) fake.put(emp("K" + i, "인원" + i, "D100", false, ACTIVE));
        assertThat(sync.sync().status()).isEqualTo("SUCCESS");
        for (int i = 0; i < 4; i++) fake.remove(no("K" + i));

        var r = sync.sync();

        assertThat(r.status()).isEqualTo("ABORTED");
        assertThat(r.message()).contains("급감");
    }

    @Test
    @DisplayName("안전장치: 신규 회수가 한도(3명) 초과 → ABORTED, 아무도 회수되지 않음")
    void abortOnMassRevoke() {
        Project p = project("D100");
        List<AppUser> users = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) {
            AppUser u = syncedUser("M" + i, "D100", false);
            member(p, u, "MEMBER");
            users.add(u);
        }
        for (int i = 0; i < 4; i++) fake.update(no("M" + i), e -> withStatus(e, RETIRED));

        var r = sync.sync();

        assertThat(r.status()).isEqualTo("ABORTED");
        for (AppUser u : users) {
            assertThat(userRepo.findById(u.getUserId()).orElseThrow().getEmploymentStatus()).isEqualTo("ACTIVE");
            assertThat(memberRepo.findActiveByUserId(u.getUserId(), today)).hasSize(1);
        }
        assertThat(memberEvents(p)).isEmpty();
    }

    @Test
    @DisplayName("e-HR 장애 → FAILED, 사용자 데이터 그대로, 권한 검사는 로컬 값으로 계속 동작")
    void ehrOutage() {
        AppUser u = syncedUser("F1", "D100", false);
        Project p = project("D100");
        member(p, u, "MEMBER");
        fake.update(no("F1"), e -> withStatus(e, RETIRED));    // 장애가 아니었다면 회수됐을 변경
        fake.failWith(new IllegalStateException("e-HR 접속 시간 초과"));

        var r = sync.sync();

        assertThat(r.status()).isEqualTo("FAILED");
        assertThat(r.message()).contains("접속 시간 초과");
        assertThat(userRepo.findById(u.getUserId()).orElseThrow().getEmploymentStatus()).isEqualTo("ACTIVE");
        AuthFixture.loginAs(u);
        assertThatCode(() -> checker.checkRead(p.getProjectId())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("실행 중(RUNNING)인 동기화가 있으면 건너뛰고 변경하지 않음")
    void skipWhenRunning() {
        jdbc.update("INSERT INTO ehr_sync_run (started_at, status, created_by, updated_by) VALUES (?, 'RUNNING', 'test', 'test')",
            OffsetDateTime.now(clock).minusMinutes(5));
        fake.put(emp("W1", "대기", "D100", false, ACTIVE));

        var r = sync.sync();

        assertThat(r.status()).isEqualTo("RUNNING");
        assertThat(userRepo.findByEmpNo(no("W1"))).isEmpty();
    }

    @Test
    @DisplayName("6시간이 지난 RUNNING은 비정상 종료(FAILED)로 정리하고 동기화를 진행")
    void staleRunningIsClosed() {
        jdbc.update("INSERT INTO ehr_sync_run (started_at, status, created_by, updated_by) VALUES (?, 'RUNNING', 'test', 'test')",
            OffsetDateTime.now(clock).minusHours(7));
        fake.put(emp("ST1", "정리", "D100", false, ACTIVE));

        var r = sync.sync();

        assertThat(r.status()).isEqualTo("SUCCESS");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ehr_sync_run WHERE status = 'RUNNING'", Long.class)).isZero();
        assertThat(jdbc.queryForObject(
            "SELECT message FROM ehr_sync_run WHERE status = 'FAILED' ORDER BY run_id LIMIT 1", String.class))
            .contains("비정상 종료");
    }

    @Test
    @DisplayName("조회 이후 단계의 예상 못 한 오류(부서명 누락) → FAILED로 끝나고 RUNNING이 남지 않아 다음 실행이 막히지 않음")
    void unexpectedErrorDoesNotLeaveRunning() {
        fake.put(emp("X1", "사원", "D100", false, ACTIVE));
        fake.putDept(new EhrDept("BAD" + tag, null, null, true));    // dept_name NOT NULL 위반

        var failed = sync.sync();

        assertThat(failed.status()).isEqualTo("FAILED");
        assertThat(failed.message()).contains("동기화 중 오류");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ehr_sync_run WHERE status = 'RUNNING'", Long.class)).isZero();

        fake.putDept(new EhrDept("BAD" + tag, "정상화된 부서", null, true));
        assertThat(sync.sync().status()).isEqualTo("SUCCESS");
    }

    @Test
    @DisplayName("DB가 RUNNING을 1건만 허용 (배치·수동 실행 동시 진입 차단, V5)")
    void singleRunningEnforcedByDb() {
        jdbc.update("INSERT INTO ehr_sync_run (started_at, status, created_by, updated_by) VALUES (now(), 'RUNNING', 'a', 'a')");
        assertThatThrownBy(() ->
            jdbc.update("INSERT INTO ehr_sync_run (started_at, status, created_by, updated_by) VALUES (now(), 'RUNNING', 'b', 'b')"))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("동시에 두 번 실행 → 한쪽만 반영되고 회수 이벤트는 1건")
    void concurrentSyncAppliesOnce() throws Exception {
        AppUser u = syncedUser("C1", "D300", false);
        Project p = project("D100");
        member(p, u, "MEMBER");
        fake.update(no("C1"), e -> withStatus(e, RETIRED));

        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        var start = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.Callable<EhrSyncRunResponse> task = () -> { start.await(); return sync.sync(); };
        var f1 = pool.submit(task);
        var f2 = pool.submit(task);
        start.countDown();
        var results = List.of(f1.get(), f2.get());
        pool.shutdown();

        assertThat(results).extracting(EhrSyncRunResponse::status).contains("SUCCESS");
        assertThat(memberEvents(p)).hasSize(1);
    }

    @Test
    @DisplayName("관리자가 수동 실행해도 자동 회수 이벤트 작성자는 system")
    void adminRunAuthorIsSystem() {
        AppUser adminUser = syncedUser("AU1", "D900", false);
        roleRepo.save(new AppUserRole(adminUser.getUserId(), "SYS_ADMIN"));
        AppUser u = syncedUser("AU2", "D300", false);
        Project p = project("D100");
        member(p, u, "MEMBER");
        fake.update(no("AU2"), e -> withStatus(e, RETIRED));

        AuthFixture.loginAs(adminUser);
        admin.runNow(false);

        assertThat(jdbc.queryForList(
            "SELECT author FROM timeline_event WHERE project_id = ? AND type = 'MEMBER_CHANGED'", String.class,
            p.getProjectId())).containsExactly("system");
    }

    @Test
    @DisplayName("퇴사 → 투입 예정(미래 투입일) 참여는 이탈일 = 투입일로 끝내고 '투입 예정 취소'로 기록")
    void retireEndsFutureMembership() {
        AppUser u = syncedUser("FJ1", "D300", false);
        Project p = project("D100");
        ProjectMember future = member(p, u, "MEMBER");
        LocalDate joinAt = today.plusMonths(1);
        future.setJoinedAt(joinAt);
        memberRepo.save(future);
        fake.update(no("FJ1"), e -> withStatus(e, RETIRED));

        sync.sync();

        ProjectMember after = memberRepo.findById(future.getMemberId()).orElseThrow();
        assertThat(after.getLeftAt()).isEqualTo(joinAt);
        assertThat(after.getLeftAt()).isAfterOrEqualTo(after.getJoinedAt());
        assertThat(memberEvents(p)).singleElement()
            .satisfies(e -> assertThat((String) e.get("summary")).contains("투입 예정 취소").doesNotContain("참여 종료"));
        // 투입일이 와도 권한은 없다
        assertThat(memberRepo.findActiveByUserId(u.getUserId(), joinAt)).isEmpty();
    }

    @Test
    @DisplayName("같은 회차에 부서 이동 + 퇴사 → 회수만 하고 '권한 유지' 알림은 보내지 않음")
    void deptChangeAndRetireSameRun() {
        AppUser pm = syncedUser("DR1PM", "D100", false);
        AppUser mover = syncedUser("DR1", "D300", false);
        Project p = project("D100");
        member(p, pm, "PM");
        member(p, mover, "MEMBER");
        fake.update(no("DR1"), e -> withStatus(withDept(e, "D400", "품질팀"), RETIRED));

        var r = sync.sync();

        assertThat(r.revokedCount()).isEqualTo(1);
        assertThat(r.deptChangedCount()).isEqualTo(1);
        assertThat(memberRepo.findActiveByUserId(mover.getUserId(), today)).isEmpty();
        assertThat(notifications(p)).noneMatch(n -> "MEMBER_DEPT_CHANGED".equals(n.get("type")));
        assertThat(changeTypes(mover)).contains("DEPT_CHANGED", "STATUS_CHANGED");
    }

    @Test
    @DisplayName("동시 실행 충돌 직후 상대 실행이 이미 끝났으면 → 오류 대신 가장 최근 실행을 돌려줌")
    void conflictAfterOtherRunFinished() {
        // 직전에 끝난 실행
        jdbc.update("INSERT INTO ehr_sync_run (started_at, finished_at, status, created_by, updated_by) "
            + "VALUES (now(), now(), 'SUCCESS', 'other', 'other')");
        // RUNNING 등록이 유일 인덱스 충돌로 실패하는 상황 (그 사이 상대 실행이 끝나 RUNNING 행은 없음)
        org.mockito.Mockito.doThrow(new org.springframework.dao.DataIntegrityViolationException("uq_ehr_sync_run_single_running"))
            .when(runRepoSpy).saveAndFlush(org.mockito.ArgumentMatchers.argThat(
                (EhrSyncRun run) -> run != null && run.getRunId() == null && "RUNNING".equals(run.getStatus())));
        try {
            var r = sync.sync();
            assertThat(r.status()).isEqualTo("SUCCESS");
            assertThat(r.runId()).isNotNull();
        } finally {
            org.mockito.Mockito.reset(runRepoSpy);
        }
    }

    @Test
    @DisplayName("한 사용자 반영 실패(이미 다른 사번에 붙은 로컬 계정과 로그인 계정이 같음) → 나머지는 반영, failedCount=1, SUCCESS")
    void partialFailure() {
        // 이름 누락 같은 필수값 문제와 e-HR 안의 로그인 계정 중복은 검증에서 건너뛴다.
        // 여기서는 e-HR 목록 안에서는 유일하지만 로컬 username과 부딪혀 DB 제약에 걸리는 경우
        syncedUser("G0", "D100", false);
        fake.remove(no("G0"));
        fake.put(emp("G1", "정상", "D100", false, ACTIVE));
        fake.put(new EhrEmployee(no("G2"), login("G0"), "계정중복", null, "D100", "부서", "선임", null, false, ACTIVE));

        var r = sync.sync();

        assertThat(r.status()).isEqualTo("SUCCESS");
        assertThat(r.failedCount()).isEqualTo(1);
        assertThat(r.message()).contains("반영 실패 1명");
        assertThat(userRepo.findByEmpNo(no("G1"))).isPresent();
        assertThat(userRepo.findByEmpNo(no("G2"))).isEmpty();
    }

    @Test
    @DisplayName("관리자 API: SYS_ADMIN만 실행·조회")
    void adminOnly() {
        AppUser plain = syncedUser("A1", "D100", false);
        AuthFixture.loginAs(plain);
        assertThatThrownBy(() -> admin.runNow(false)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> admin.recentRuns()).isInstanceOf(AccessDeniedException.class);

        roleRepo.save(new AppUserRole(plain.getUserId(), "SYS_ADMIN"));
        assertThat(admin.runNow(false).status()).isEqualTo("SUCCESS");
        assertThat(admin.runNow(true).dryRun()).isTrue();
        assertThat(admin.recentRuns()).isNotEmpty();
    }

    // =========================================================================
    // 스테이징·검증·dry-run (slice-ehr-db.md §2, §4)
    // =========================================================================

    @Test
    @DisplayName("스테이징: 회차마다 받은 값 그대로 (원본 코드·매핑 결과)")
    void stagingKeepsRawRows() {
        fake.put(emp("S1", "스테이징", "D100", true, ACTIVE));
        fake.put(emp("S2", "스테이징2", "D100", false, RETIRED));
        fake.putDept(new EhrDept("D100", "가상부서", null, true));

        var r = sync.sync();

        List<Map<String, Object>> rows = jdbc.queryForList(
            "SELECT emp_no, status_code, mapped_status, dept_head FROM ehr_stg_employee WHERE run_id = ? ORDER BY emp_no",
            r.runId());
        assertThat(rows).extracting(m -> m.get("emp_no")).containsExactly(no("S1"), no("S2"));
        assertThat(rows.get(0)).containsEntry("status_code", "ACTIVE").containsEntry("mapped_status", "ACTIVE")
            .containsEntry("dept_head", true);
        assertThat(rows.get(1)).containsEntry("mapped_status", "RETIRED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ehr_stg_dept WHERE run_id = ?", Integer.class, r.runId()))
            .isEqualTo(1);
    }

    @Test
    @DisplayName("모르는 재직 코드 → ABORTED, 반영 없음, 스테이징에는 원본 코드가 남음")
    void unknownStatusCodeAborts() {
        AppUser u = syncedUser("K1", "D100", false);
        fake.update(no("K1"), e -> withDept(e, "D200", "다른부서"));
        fake.putRaw(new EhrEmployee(no("K2"), login("K2"), "모름", null, "D100", "부서", null, null, false, "X9", null));

        var r = sync.sync();

        assertThat(r.status()).isEqualTo("ABORTED");
        assertThat(r.message()).contains("매핑에 없는 재직상태 코드: X9(1명)", "ehr.mapping.status");
        assertThat(userRepo.findByEmpNo(no("K2"))).isEmpty();
        assertThat(userRepo.findById(u.getUserId()).orElseThrow().getDeptCode()).isEqualTo("D100");
        assertThat(jdbc.queryForList(
            "SELECT mapped_status FROM ehr_stg_employee WHERE run_id = ? AND status_code = 'X9'", r.runId()))
            .singleElement().satisfies(m -> assertThat(m.get("mapped_status")).isNull());
    }

    @Test
    @DisplayName("사번 중복 → ABORTED, 반영 없음")
    void duplicateEmpNoAborts() {
        fake.put(emp("D1", "중복", "D100", false, ACTIVE));
        fake.putRaw(emp("D1", "중복둘", "D200", false, ACTIVE));

        var r = sync.sync();

        assertThat(r.status()).isEqualTo("ABORTED");
        assertThat(r.message()).isEqualTo("사번 중복 1건");
        assertThat(userRepo.findByEmpNo(no("D1"))).isEmpty();
    }

    @Test
    @DisplayName("필수값이 빈 행이 한도 이하 → 그 행만 건너뛰고 나머지 반영")
    void fewBlankRowsSkipped() {
        fake.put(emp("B1", "정상", "D100", false, ACTIVE));
        fake.putRaw(new EhrEmployee(no("B2"), login("B2"), " ", null, "D100", "부서", null, null, false, ACTIVE));

        var r = sync.sync();

        assertThat(r.status()).isEqualTo("SUCCESS");
        assertThat(r.fetchedCount()).isEqualTo(2);
        assertThat(r.createdCount()).isEqualTo(1);
        assertThat(r.message()).contains("필수값 누락 1명 제외");
        assertThat(userRepo.findByEmpNo(no("B2"))).isEmpty();
    }

    @Test
    @DisplayName("필수값이 빈 행이 한도(기본 5명)를 넘음 → ABORTED")
    void manyBlankRowsAbort() {
        fake.put(emp("M0", "정상", "D100", false, ACTIVE));
        for (int i = 1; i <= 6; i++) {
            fake.putRaw(new EhrEmployee(no("M" + i), login("M" + i), "이름", null, null, null, null, null, false, ACTIVE));
        }

        var r = sync.sync();

        assertThat(r.status()).isEqualTo("ABORTED");
        assertThat(r.message()).contains("필수값(사번·이름·부서코드) 누락 6명", "한도 5명");
        assertThat(userRepo.findByEmpNo(no("M0"))).isEmpty();
    }

    @Test
    @DisplayName("dry-run → 아무것도 바꾸지 않고, 예정 건수는 실제 반영 결과와 같다")
    void dryRunChangesNothingAndMatchesRealRun() {
        AppUser leaving = syncedUser("R1", "D100", false);
        AppUser moving = syncedUser("R2", "D100", false);
        AppUser same = syncedUser("R3", "D100", false);
        Project p = project("D100");
        member(p, leaving, "MEMBER");
        member(p, moving, "PM");
        fake.update(no("R1"), e -> withStatus(e, RETIRED));
        fake.update(no("R2"), e -> withDept(e, "D200", "다른부서"));
        fake.put(emp("R4", "신규", "D100", false, ACTIVE));

        var dry = sync.sync(true);

        assertThat(dry.status()).isEqualTo("SUCCESS");
        assertThat(dry.dryRun()).isTrue();
        assertThat(dry.message()).startsWith("dry-run: 반영하지 않음");
        assertThat(List.of(dry.createdCount(), dry.updatedCount(), dry.revokedCount(), dry.deptChangedCount()))
            .containsExactly(1, 2, 1, 1);
        // 바뀐 것이 없다
        assertThat(userRepo.findById(leaving.getUserId()).orElseThrow().getEmploymentStatus()).isEqualTo("ACTIVE");
        assertThat(userRepo.findById(moving.getUserId()).orElseThrow().getDeptCode()).isEqualTo("D100");
        assertThat(userRepo.findByEmpNo(no("R4"))).isEmpty();
        assertThat(memberRepo.findActiveByUserId(leaving.getUserId(), today)).hasSize(1);
        assertThat(changeTypes(leaving)).isEmpty();
        assertThat(changeTypes(same)).isEmpty();
        assertThat(memberEvents(p)).isEmpty();
        assertThat(notifications(p)).isEmpty();

        var real = sync.sync();

        assertThat(real.dryRun()).isFalse();
        assertThat(List.of(real.createdCount(), real.updatedCount(), real.revokedCount(), real.deptChangedCount()))
            .containsExactly(1, 2, 1, 1);
        assertThat(memberRepo.findActiveByUserId(leaving.getUserId(), today)).isEmpty();
    }

    @Test
    @DisplayName("dry-run도 검증·안전장치에 걸리면 ABORTED")
    void dryRunStillChecksGuards() {
        for (int i = 1; i <= 4; i++) {
            syncedUser("G" + i, "D100", false);
        }
        for (int i = 1; i <= 4; i++) {
            fake.update(no("G" + i), e -> withStatus(e, RETIRED));
        }

        var r = sync.sync(true);

        assertThat(r.status()).isEqualTo("ABORTED");
        assertThat(r.dryRun()).isTrue();
        assertThat(r.message()).contains("신규 회수 대상 4명");
    }

    @Test
    @DisplayName("스테이징은 최근 N회차(테스트 설정 3)만 남기고, 실행 이력은 남긴다")
    void stagingKeepsRecentRunsOnly() {
        fake.put(emp("P1", "보관", "D100", false, ACTIVE));
        List<Long> runIds = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) {
            runIds.add(sync.sync(i % 2 == 0).runId());
        }

        assertThat(jdbc.queryForList("SELECT DISTINCT run_id FROM ehr_stg_employee ORDER BY run_id", Long.class))
            .containsExactlyElementsOf(runIds.subList(2, 5));
        assertThat(jdbc.queryForList("SELECT DISTINCT run_id FROM ehr_stg_dept", Long.class))
            .allMatch(id -> runIds.subList(2, 5).contains(id));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ehr_sync_run", Integer.class)).isEqualTo(5);
    }

    // =========================================================================
    // E-13 퇴직자 신규 생성 안 함, E-10 로그인 계정 중복
    // =========================================================================

    @Test
    @DisplayName("E-13: 로컬 계정이 없는 퇴직자는 만들지 않는다 (dry-run 예정 건수도 같음), 사번 없는 기존 계정은 로그인 계정으로 찾아 회수")
    void retiredWithoutAccountIsNotCreated() {
        AppUser legacy = userRepo.save(AuthFixture.newUser("legacy-ret", "D100", false, "ACTIVE"));
        fake.put(emp("E1", "신규재직", "D100", false, ACTIVE));
        fake.put(emp("E2", "옛퇴직자", "D100", false, RETIRED));
        fake.put(new EhrEmployee(no("E3"), legacy.getUsername(), "레거시퇴직", null, "D100", "부서",
            "선임", null, false, RETIRED));

        var dry = sync.sync(true);
        var real = sync.sync();

        for (var r : List.of(dry, real)) {
            assertThat(r.status()).isEqualTo("SUCCESS");
            assertThat(r.createdCount()).isEqualTo(1);
            assertThat(r.revokedCount()).isEqualTo(1);
            assertThat(r.failedCount()).isZero();
            assertThat(r.message()).contains("계정 없는 퇴직자 1명 생성 안 함");
        }
        assertThat(userRepo.findByEmpNo(no("E1"))).isPresent();
        assertThat(userRepo.findByEmpNo(no("E2"))).isEmpty();
        AppUser linked = userRepo.findById(legacy.getUserId()).orElseThrow();
        assertThat(linked.getEmpNo()).isEqualTo(no("E3"));
        assertThat(linked.getEmploymentStatus()).isEqualTo("RETIRED");
    }

    @Test
    @DisplayName("E-10: 재직자끼리 로그인 계정이 겹치면 계정이 없는 사람은 건너뛰고(실패 아님), 사번으로 맞는 계정은 그대로 갱신")
    void duplicateLoginIdAmongActiveIsSkipped() {
        AppUser known = syncedUser("D1", "D100", false);
        String shared = login("D1");
        fake.update(no("D1"), e -> withDept(e, "D200", "다른부서"));
        fake.put(new EhrEmployee(no("D2"), shared, "겹침1", null, "D100", "부서", "선임", null, false, ACTIVE));
        fake.put(new EhrEmployee(no("D3"), " " + shared.toUpperCase() + " ", "겹침2", null, "D100", "부서",
            "선임", null, false, ACTIVE));
        fake.put(emp("D4", "정상", "D100", false, ACTIVE));

        var dry = sync.sync(true);
        var real = sync.sync();

        for (var r : List.of(dry, real)) {
            assertThat(r.status()).isEqualTo("SUCCESS");
            assertThat(r.createdCount()).isEqualTo(1);
            assertThat(r.deptChangedCount()).isEqualTo(1);
            assertThat(r.failedCount()).isZero();
            assertThat(r.message()).contains("로그인 계정 중복 2명 제외");
        }
        assertThat(userRepo.findById(known.getUserId()).orElseThrow().getDeptCode()).isEqualTo("D200");
        assertThat(userRepo.findByEmpNo(no("D2"))).isEmpty();
        assertThat(userRepo.findByEmpNo(no("D3"))).isEmpty();
        assertThat(userRepo.findByEmpNo(no("D4"))).isPresent();
    }

    @Test
    @DisplayName("E-10: 재직자 1명과 퇴직자가 로그인 계정이 겹치면 재직자만 기존 계정에 연결, 퇴직자는 그 계정을 가로채지 않음")
    void duplicateLoginIdWithRetiredPrefersActive() {
        AppUser legacy = userRepo.save(AuthFixture.newUser("legacy-dup", "D100", false, "ACTIVE"));
        // 퇴직자를 먼저 넣어, 순서상 먼저 처리돼도 계정을 가져가지 못하는지 본다
        fake.put(new EhrEmployee(no("K1"), legacy.getUsername(), "퇴직동명", null, "D100", "부서",
            "선임", null, false, RETIRED));
        fake.put(new EhrEmployee(no("K2"), legacy.getUsername(), "재직동명", null, "D100", "부서",
            "선임", null, false, ACTIVE));

        var r = sync.sync();

        assertThat(r.status()).isEqualTo("SUCCESS");
        assertThat(r.revokedCount()).isZero();
        assertThat(r.message()).contains("계정 없는 퇴직자 1명 생성 안 함").doesNotContain("로그인 계정 중복");
        AppUser linked = userRepo.findById(legacy.getUserId()).orElseThrow();
        assertThat(linked.getEmpNo()).isEqualTo(no("K2"));
        assertThat(linked.getEmploymentStatus()).isEqualTo("ACTIVE");
        assertThat(userRepo.findByEmpNo(no("K1"))).isEmpty();
    }

    // =========================================================================
    // 이메일 = 한 사람, 본사·자회사 겸직 (V21, 결정 E-14)
    // =========================================================================

    @Test
    @DisplayName("같은 이메일 2행(본사·자회사) → 사용자 1명 + 소속 2개, 대표는 본사")
    void dualAffiliationCreatesOneUser() {
        fake.put(hq("G1", "D100", false, ACTIVE));
        fake.put(sub("G1", "S100", false, ACTIVE));

        var r = sync.sync();

        assertThat(r.createdCount()).isEqualTo(1);
        assertThat(r.message()).contains("겸직(같은 이메일) 1명");
        AppUser u = userRepo.findByEmpNo(no("G1")).orElseThrow();
        assertThat(u.getUsername()).isEqualTo(login("G1"));
        assertThat(u.getDeptCode()).isEqualTo("D100");
        assertThat(u.getEmail()).isEqualTo(mail("G1"));
        assertThat(affiliationRepo.findByUserIdOrderByEmpNo(u.getUserId()))
            .extracting(AppUserAffiliation::getEmpNo, AppUserAffiliation::getCompany, AppUserAffiliation::getDeptCode)
            .containsExactlyInAnyOrder(
                org.assertj.core.groups.Tuple.tuple(no("G1"), "HQ", "D100"),
                org.assertj.core.groups.Tuple.tuple(subNo("G1"), "SUB", "S100"));

        assertThat(sync.sync().updatedCount()).isZero();   // 멱등
    }

    @Test
    @DisplayName("같은 사람의 소속끼리 로그인 계정이 같아도 중복으로 건너뛰지 않음")
    void sameLoginWithinPersonIsNotDuplicate() {
        fake.put(hq("G2", "D100", false, ACTIVE));
        EhrEmployee s = sub("G2", "S100", false, ACTIVE);
        fake.put(new EhrEmployee(s.empNo(), login("G2"), s.name(), s.email(), s.deptCode(), s.deptName(),
            s.rankName(), s.positionCode(), s.deptHead(), s.status()));

        var r = sync.sync();

        assertThat(r.createdCount()).isEqualTo(1);
        assertThat(r.message()).doesNotContain("로그인 계정 중복");
    }

    @Test
    @DisplayName("본사 소속만 퇴직, 자회사 재직 → 회수 없음, 대표 소속은 자회사로, PM에게 소속 변경 알림")
    void hqRetiredSubActiveKeepsAccess() {
        AppUser u = dualUser("G3");
        AppUser pm = syncedUser("G3PM", "D900", false);
        Project p = project("D100");
        member(p, u, "MEMBER");
        member(p, pm, "PM");
        fake.update(no("G3"), e -> withStatus(e, RETIRED));

        var r = sync.sync();

        assertThat(r.revokedCount()).isZero();
        AppUser after = userRepo.findById(u.getUserId()).orElseThrow();
        assertThat(after.getEmploymentStatus()).isEqualTo("ACTIVE");
        assertThat(after.getEmpNo()).isEqualTo(subNo("G3"));
        assertThat(after.getDeptCode()).isEqualTo("S100");
        assertThat(memberRepo.findActiveByUserId(u.getUserId(), today)).hasSize(1);
        assertThat(notifications(p)).singleElement().satisfies(n -> {
            assertThat(n.get("type")).isEqualTo("MEMBER_DEPT_CHANGED");
            assertThat((String) n.get("message")).contains("본사 부서-D100 · 자회사 부서-S100 → 부서-S100");
        });
    }

    @Test
    @DisplayName("두 소속 모두 퇴직 → 회수")
    void bothRetiredRevokes() {
        AppUser u = dualUser("G4");
        Project p = project("D100");
        member(p, u, "MEMBER");
        fake.update(no("G4"), e -> withStatus(e, RETIRED));
        fake.update(subNo("G4"), e -> withStatus(e, RETIRED));

        var r = sync.sync();

        assertThat(r.revokedCount()).isEqualTo(1);
        assertThat(userRepo.findById(u.getUserId()).orElseThrow().getEmploymentStatus()).isEqualTo("RETIRED");
        assertThat(memberRepo.findActiveByUserId(u.getUserId(), today)).isEmpty();
    }

    @Test
    @DisplayName("자회사 소속의 팀장 → 그 부서 주관 사업을 소관 팀장으로 조회, PM 공백 알림도 받음")
    void subsidiaryDeptHeadScope() {
        String subDept = "SH" + tag;
        fake.put(hq("G5", "D100", false, ACTIVE));
        fake.put(sub("G5", subDept, true, ACTIVE));
        sync.sync();
        clearRuns();
        AppUser head = userRepo.findByEmpNo(no("G5")).orElseThrow();
        assertThat(head.isDeptHead()).isFalse();   // 대표(본사) 소속은 팀장이 아님

        Project p = project(subDept);
        AuthFixture.loginAs(head);
        assertThatCode(() -> checker.checkRead(p.getProjectId())).doesNotThrowAnyException();
        AuthFixture.logout();

        AppUser pm = syncedUser("G5PM", "D300", false);
        member(p, pm, "PM");
        fake.update(no("G5PM"), e -> withStatus(e, RETIRED));
        sync.sync();

        assertThat(notifications(p)).singleElement().satisfies(n -> {
            assertThat(n.get("type")).isEqualTo("PM_REVOKED");
            assertThat(((Number) n.get("recipient_id")).longValue()).isEqualTo(head.getUserId());
        });
    }

    @Test
    @DisplayName("소속 정보가 없던 기존 계정(V21 이전) → 소속만 채우고 부서 이동 알림은 없음")
    void legacyUserGetsAffiliationWithoutDeptNotice() {
        AppUser u = syncedUser("G6", "D100", false);
        jdbc.update("DELETE FROM app_user_affiliation WHERE user_id = ?", u.getUserId());
        AppUser pm = syncedUser("G6PM", "D900", false);
        Project p = project("D100");
        member(p, u, "MEMBER");
        member(p, pm, "PM");

        sync.sync();

        assertThat(affiliationRepo.findByUserIdOrderByEmpNo(u.getUserId())).hasSize(1);
        assertThat(changeTypes(u)).doesNotContain("DEPT_CHANGED", "STATUS_CHANGED", "POSITION_CHANGED");
        assertThat(notifications(p)).isEmpty();
    }

    @Test
    @DisplayName("겸직 변경도 dry-run 예정 건수 = 실제 반영 건수")
    void dryRunMatchesForDualAffiliation() {
        dualUser("G7");
        AppUser single = syncedUser("G8", "D100", false);
        fake.update(no("G7"), e -> withStatus(e, RETIRED));          // 본사만 퇴직 → 갱신·부서 이동, 회수 없음
        fake.put(sub("G8", "S200", false, ACTIVE));                   // 자회사 겸직 추가 → 갱신·부서 이동
        EhrEmployee hq8 = fake.fetchAllEmployees().stream().filter(e -> e.empNo().equals(no("G8"))).findFirst().orElseThrow();
        assertThat(hq8.email()).isEqualTo(single.getEmail());

        var dry = sync.sync(true);
        clearRuns();
        var real = sync.sync();

        assertThat(dry.createdCount()).isEqualTo(real.createdCount());
        assertThat(dry.updatedCount()).isEqualTo(real.updatedCount()).isEqualTo(2);
        assertThat(dry.revokedCount()).isEqualTo(real.revokedCount()).isZero();
        assertThat(dry.deptChangedCount()).isEqualTo(real.deptChangedCount()).isEqualTo(2);
    }

    // =========================================================================
    // 헬퍼
    // =========================================================================

    /** 실행 이력·스테이징·변경 기록을 비운다 (스테이징이 실행 이력을 참조하므로 먼저 지운다) */
    private void clearRuns() {
        jdbc.update("DELETE FROM ehr_change_log");
        jdbc.update("DELETE FROM ehr_stg_employee");
        jdbc.update("DELETE FROM ehr_stg_dept");
        jdbc.update("DELETE FROM ehr_sync_run");
    }

    private String no(String key) { return "T" + tag + key; }

    private String login(String key) { return "u" + tag + key.toLowerCase(); }

    private String subNo(String key) { return "PA" + tag + key; }

    private String mail(String key) { return login(key) + "@example.internal"; }

    /** 본사 행 (사번 T…, 회사 구분 HQ) */
    private EhrEmployee hq(String key, String dept, boolean head, EmploymentStatus status) {
        return new EhrEmployee(no(key), login(key), "겸직" + key, mail(key), dept, "부서-" + dept, "선임",
            head ? "TEAM_LEAD" : null, head, status);
    }

    /** 같은 사람의 자회사 행 (사번 PA…, 같은 이메일, 로그인 계정은 사번) */
    private EhrEmployee sub(String key, String dept, boolean head, EmploymentStatus status) {
        return new EhrEmployee(subNo(key), subNo(key), "겸직" + key, mail(key), dept, "부서-" + dept, "책임",
            head ? "TEAM_LEAD" : null, head, status);
    }

    /** 본사 D100 + 자회사 S100 겸직 사용자를 만들고 한 번 동기화한다 */
    private AppUser dualUser(String key) {
        fake.put(hq(key, "D100", false, ACTIVE));
        fake.put(sub(key, "S100", false, ACTIVE));
        sync.sync();
        clearRuns();
        return userRepo.findByEmpNo(no(key)).orElseThrow();
    }


    private EhrEmployee emp(String key, String name, String dept, boolean head, EmploymentStatus status) {
        return new EhrEmployee(no(key), login(key), name, login(key) + "@example.internal", dept,
            "부서-" + dept, "선임", head ? "TEAM_LEAD" : null, head, status);
    }

    /** e-HR에 등록하고 한 번 동기화해 로컬 사용자를 만든다 (이후 변경만 비교하기 위해). */
    private AppUser syncedUser(String key, String dept, boolean head) {
        fake.put(emp(key, "사원" + key, dept, head, ACTIVE));
        sync.sync();
        clearRuns();
        return userRepo.findByEmpNo(no(key)).orElseThrow();
    }

    private Project project(String ownerDept) {
        Project p = new Project();
        p.setName("가상 동기화 사업 " + tag);
        p.setType("INTERNAL");
        p.setOwnerDeptCode(ownerDept);
        return projectRepo.save(p);
    }

    private ProjectMember member(Project p, AppUser u, String role) {
        return member(p, u, role, null);
    }

    private ProjectMember member(Project p, AppUser u, String role, LocalDate leftAt) {
        ProjectMember m = new ProjectMember();
        m.setProject(p);
        m.setUserId(u.getUserId());
        m.setRole(role);
        m.setJoinedAt(LocalDate.of(2026, 1, 1));
        m.setLeftAt(leftAt);
        return memberRepo.save(m);
    }

    private List<String> changeTypes(AppUser u) {
        return jdbc.queryForList("SELECT change_type FROM ehr_change_log WHERE user_id = ? ORDER BY change_id",
            String.class, u.getUserId());
    }

    private List<Map<String, Object>> memberEvents(Project p) {
        return jdbc.queryForList(
            "SELECT summary, reason, source FROM timeline_event WHERE project_id = ? AND type = 'MEMBER_CHANGED'",
            p.getProjectId());
    }

    private List<Map<String, Object>> notifications(Project p) {
        return jdbc.queryForList("SELECT type, recipient_id, message FROM notification WHERE project_id = ?",
            p.getProjectId());
    }

    private static EhrEmployee withStatus(EhrEmployee e, EmploymentStatus s) {
        return new EhrEmployee(e.empNo(), e.loginId(), e.name(), e.email(), e.deptCode(), e.deptName(),
            e.rankName(), e.positionCode(), e.deptHead(), s);
    }

    private static EhrEmployee withDept(EhrEmployee e, String code, String name) {
        return new EhrEmployee(e.empNo(), e.loginId(), e.name(), e.email(), code, name,
            e.rankName(), e.positionCode(), e.deptHead(), e.status());
    }

    private static EhrEmployee withRank(EhrEmployee e, String rank) {
        return new EhrEmployee(e.empNo(), e.loginId(), e.name(), e.email(), e.deptCode(), e.deptName(),
            rank, e.positionCode(), e.deptHead(), e.status());
    }
}
