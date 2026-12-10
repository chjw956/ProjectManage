package com.example.projtrack.auth.ehr;

import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.domain.Dept;
import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.auth.repository.AppUserRoleRepository;
import com.example.projtrack.auth.repository.DeptRepository;
import com.example.projtrack.history.HistoryRecorder;
import com.example.projtrack.notify.NotificationService;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.domain.ProjectMember;
import com.example.projtrack.project.repository.ProjectMemberRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * e-HR → 로컬 app_user 동기화 (docs/plans/slice-auth-ehr.md §4.3~4.5, slice-ehr-db.md §2).
 *
 * <p>순서: 조회 → 스테이징(원본 그대로) → 검증 → 안전장치 → (dry-run이면 예정 건수만) → 반영 → 스테이징 정리</p>
 *
 * <ul>
 *   <li>조회 실패 → FAILED, DB 변경 없음. 플랫폼은 마지막 동기화 값으로 계속 동작한다</li>
 *   <li>검증(모르는 재직 코드, 사번 중복, 필수값 누락 과다)·안전장치(빈 목록, 건수 급감, 대량 회수) → ABORTED, DB 변경 없음</li>
 *   <li>dry-run → 사용자·부서·참여·알림·타임라인을 바꾸지 않고 예정 건수만 기록</li>
 *   <li>사용자마다 별도 트랜잭션: 한 명이 실패해도 나머지는 반영한다</li>
 *   <li>퇴사·휴직 → 활성 참여 left_at = 오늘 + 사업마다 MEMBER_CHANGED(AUTO). 행은 지우지 않는다</li>
 *   <li>부서 이동 → 권한 유지, 참여 사업 PM에게 알림</li>
 *   <li>복직 → 참여를 자동으로 되살리지 않는다 (D4)</li>
 * </ul>
 */
@Slf4j
@Service
public class EhrSyncService {

    /** RUNNING 판정 창 (시간). 이보다 오래된 RUNNING은 비정상 종료로 보고 FAILED 처리한다. */
    private static final int RUNNING_WINDOW_HOURS = 6;

    private final ObjectProvider<EhrClient> clientProvider;
    private final EhrProperties props;
    private final AppUserRepository userRepo;
    private final AppUserRoleRepository roleRepo;
    private final DeptRepository deptRepo;
    private final ProjectMemberRepository memberRepo;
    private final EhrSyncRunRepository runRepo;
    private final EhrChangeLogRepository changeLogRepo;
    private final EhrStagingStore stagingStore;
    private final HistoryRecorder historyRecorder;
    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final TransactionTemplate tx;

    public EhrSyncService(ObjectProvider<EhrClient> clientProvider, EhrProperties props,
                          AppUserRepository userRepo, AppUserRoleRepository roleRepo, DeptRepository deptRepo,
                          ProjectMemberRepository memberRepo, EhrSyncRunRepository runRepo,
                          EhrChangeLogRepository changeLogRepo, EhrStagingStore stagingStore,
                          HistoryRecorder historyRecorder,
                          NotificationService notificationService, ObjectMapper objectMapper, Clock clock,
                          PlatformTransactionManager txManager) {
        this.clientProvider = clientProvider;
        this.props = props;
        this.userRepo = userRepo;
        this.roleRepo = roleRepo;
        this.deptRepo = deptRepo;
        this.memberRepo = memberRepo;
        this.runRepo = runRepo;
        this.changeLogRepo = changeLogRepo;
        this.stagingStore = stagingStore;
        this.historyRecorder = historyRecorder;
        this.notificationService = notificationService;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    // =========================================================================

    /** 실제 반영 (매일 배치·관리자 실행). */
    public EhrSyncRunResponse sync() {
        return sync(false);
    }

    /**
     * @param dryRun true면 조회·스테이징·검증·안전장치까지만 하고, 반영 대신 예정 건수만 계산한다.
     *               사용자·부서·참여·알림·타임라인은 바뀌지 않는다 (slice-ehr-db.md §2, §6)
     */
    public EhrSyncRunResponse sync(boolean dryRun) {
        OffsetDateTime now = OffsetDateTime.now(clock);

        // 0. RUNNING 등록. DB 부분 유일 인덱스(V5)가 동시 실행을 막는다
        Long runId;
        try {
            runId = tx.execute(s -> {
                closeStaleRuns(now);
                EhrSyncRun r = new EhrSyncRun();
                r.setStartedAt(now);
                r.setStatus("RUNNING");
                r.setDryRun(dryRun);
                return runRepo.saveAndFlush(r).getRunId();
            });
        } catch (DataIntegrityViolationException e) {
            log.warn("e-HR 동기화 건너뜀: 실행 중인 동기화가 있음");
            // 충돌 직후 상대 실행이 끝났을 수 있다 → RUNNING이 없으면 가장 최근 실행을 돌려준다
            return tx.execute(s -> runRepo.findFirstByStatusOrderByStartedAtDesc("RUNNING")
                .or(runRepo::findFirstByOrderByStartedAtDesc)
                .map(EhrSyncRunResponse::of)
                .orElseThrow(() -> new IllegalStateException("동기화 실행 기록을 찾을 수 없습니다")));
        }

        // 이후 어떤 예외가 나도 RUNNING으로 남기지 않는다 (남으면 6시간 동안 동기화가 막힌다)
        try {
            return run(runId, dryRun);
        } catch (RuntimeException e) {
            log.error("e-HR 동기화 중 오류", e);
            return finish(runId, "FAILED", null, "동기화 중 오류: " + e.getMessage());
        } finally {
            purgeStaging();
        }
    }

    /** 보관 회차를 넘긴 스테이징 삭제. 실패해도 동기화 결과에는 영향이 없다. */
    private void purgeStaging() {
        try {
            int removed = tx.execute(s -> stagingStore.purgeOlderThan(props.staging().keepRuns()));
            if (removed > 0) log.info("e-HR 스테이징 정리: {}행", removed);
        } catch (RuntimeException e) {
            log.warn("e-HR 스테이징 정리 실패", e);
        }
    }

    /** 6시간이 지난 RUNNING은 비정상 종료로 보고 FAILED 처리한다. */
    private void closeStaleRuns(OffsetDateTime now) {
        for (EhrSyncRun stale : runRepo.findByStatusAndStartedAtBefore("RUNNING", now.minusHours(RUNNING_WINDOW_HOURS))) {
            stale.setStatus("FAILED");
            stale.setFinishedAt(now);
            stale.setMessage("비정상 종료로 처리 (" + RUNNING_WINDOW_HOURS + "시간 초과)");
            runRepo.saveAndFlush(stale);
        }
    }

    private EhrSyncRunResponse run(Long runId, boolean dryRun) {
        // 1. 조회 — 실패해도 DB는 그대로
        List<EhrEmployee> fetched;
        List<EhrDept> depts;
        try {
            EhrClient client = clientProvider.getIfAvailable();
            if (client == null) {
                throw new IllegalStateException("e-HR 연동이 설정되지 않았습니다 (ehr.client)");
            }
            fetched = client.fetchAllEmployees();
            depts = client.fetchAllDepts();
        } catch (RuntimeException e) {
            log.error("e-HR 조회 실패", e);
            return finish(runId, "FAILED", null, "e-HR 조회 실패: " + e.getMessage());
        }

        // 2. 스테이징: 받은 값 그대로 남긴다 (검증에 걸려도 무엇이 왔는지 볼 수 있게)
        tx.executeWithoutResult(s -> stagingStore.save(runId,
            runRepo.findById(runId).map(EhrSyncRun::getCreatedBy).orElse("system"), fetched, depts));

        // 3. 검증: 모르는 재직 코드·사번 중복·필수값 누락
        Validation v = validate(fetched);
        if (v.abortReason() != null) {
            log.warn("e-HR 동기화 중단(검증): {}", v.abortReason());
            return finish(runId, "ABORTED", counts(fetched.size()), v.abortReason());
        }
        List<EhrEmployee> employees = v.valid();

        // 4. 안전장치
        String abortReason = tx.execute(s -> checkGuards(employees));
        if (abortReason != null) {
            log.warn("e-HR 동기화 중단: {}", abortReason);
            return finish(runId, "ABORTED", counts(fetched.size()), abortReason);
        }

        // 5. dry-run: 반영하지 않고 예정 건수만
        if (dryRun) {
            Counts planned = counts(fetched.size());
            long unmatched = runReadOnly(() -> {
                employees.forEach(e -> planned.add(plan(e)));
                return countUnmatched(employees);
            });
            List<String> msg = new ArrayList<>();
            msg.add("dry-run: 반영하지 않음 (건수는 예정)");
            if (v.skipped() > 0) msg.add("필수값 누락 " + v.skipped() + "명 제외");
            if (unmatched > 0) msg.add("미매칭 " + unmatched + "명");
            return finish(runId, "SUCCESS", planned, String.join(", ", msg));
        }

        // 6. 반영
        tx.executeWithoutResult(s -> upsertDepts(depts));

        Counts c = counts(fetched.size());
        LocalDate today = LocalDate.now(clock);
        for (EhrEmployee e : employees) {
            try {
                Outcome o = tx.execute(s -> applyEmployee(runId, e, today));
                c.add(Objects.requireNonNull(o));
            } catch (RuntimeException ex) {
                log.error("e-HR 사원 반영 실패: empNo={}", e.empNo(), ex);
                c.failed++;
            }
        }

        long unmatched = tx.execute(s -> countUnmatched(employees));
        List<String> msg = new ArrayList<>();
        if (v.skipped() > 0) msg.add("필수값 누락 " + v.skipped() + "명 제외");
        if (unmatched > 0) msg.add("미매칭 " + unmatched + "명");
        if (c.failed > 0) msg.add("반영 실패 " + c.failed + "명");
        return finish(runId, "SUCCESS", c, msg.isEmpty() ? null : String.join(", ", msg));
    }

    // =========================================================================
    // 안전장치
    // =========================================================================

    /**
     * @param valid       반영할 행 (필수값이 빈 행은 뺐다)
     * @param skipped     필수값이 비어 건너뛴 행 수
     * @param abortReason 있으면 회차 전체 중단
     */
    private record Validation(List<EhrEmployee> valid, int skipped, String abortReason) {
        static Validation abort(String reason) {
            return new Validation(List.of(), 0, reason);
        }
    }

    /**
     * 반영 전에 데이터 자체를 본다 (slice-ehr-db.md §2-4).
     * <ul>
     *   <li>매핑에 없는 재직상태 코드 → 중단 (결정 E-6: 잘못 회수하는 것보다 하루 늦는 것이 안전)</li>
     *   <li>사번 중복 → 중단 (매칭 키가 흔들린다)</li>
     *   <li>사번·이름·부서코드가 빈 행 → 한도 이하면 그 행만 건너뛰고, 넘으면 중단</li>
     * </ul>
     */
    private Validation validate(List<EhrEmployee> fetched) {
        Map<String, Long> unknown = fetched.stream()
            .filter(e -> e.status() == null)
            .collect(Collectors.groupingBy(e -> e.statusCode() == null ? "(빈 값)" : e.statusCode().strip(),
                TreeMap::new, Collectors.counting()));
        if (!unknown.isEmpty()) {
            return Validation.abort("매핑에 없는 재직상태 코드: " + unknown.entrySet().stream()
                .map(en -> en.getKey() + "(" + en.getValue() + "명)").collect(Collectors.joining(", "))
                + " — ehr.mapping.status에 추가한 뒤 다시 실행");
        }

        List<EhrEmployee> valid = fetched.stream()
            .filter(e -> !blank(e.empNo()) && !blank(e.name()) && !blank(e.deptCode()))
            .toList();
        int invalid = fetched.size() - valid.size();
        var sync = props.sync();
        long invalidLimit = Math.max(sync.abortIfInvalidOver(), (long) Math.ceil(fetched.size() * sync.abortIfInvalidRatio()));
        if (invalid > invalidLimit) {
            return Validation.abort("필수값(사번·이름·부서코드) 누락 " + invalid + "명이 한도 " + invalidLimit + "명을 넘음");
        }

        long duplicated = valid.stream()
            .collect(Collectors.groupingBy(e -> e.empNo().strip(), Collectors.counting()))
            .values().stream().filter(n -> n > 1).count();
        if (duplicated > 0) {
            return Validation.abort("사번 중복 " + duplicated + "건");
        }
        return new Validation(valid, invalid, null);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private String checkGuards(List<EhrEmployee> employees) {
        if (employees.isEmpty()) {
            return "e-HR 사원 목록이 비어 있음";
        }
        var sync = props.sync();
        var prev = runRepo.findFirstByStatusOrderByStartedAtDesc("SUCCESS");
        if (prev.isPresent() && prev.get().getFetchedCount() != null && prev.get().getFetchedCount() > 0) {
            int before = prev.get().getFetchedCount();
            if (employees.size() <= before * (1 - sync.abortIfShrinkRatio())) {
                return "사원 수 급감: 직전 " + before + "명 → " + employees.size() + "명";
            }
        }
        long revokes = employees.stream()
            .filter(e -> e.status() != EmploymentStatus.ACTIVE)
            .filter(e -> findUser(e).map(u -> "ACTIVE".equals(u.getEmploymentStatus())).orElse(false))
            .count();
        long active = userRepo.countByEmploymentStatus("ACTIVE");
        long limit = Math.max(sync.abortIfRevokeOver(), (long) Math.ceil(active * sync.abortIfRevokeRatio()));
        if (revokes > limit) {
            return "신규 회수 대상 " + revokes + "명이 한도 " + limit + "명을 넘음";
        }
        return null;
    }

    // =========================================================================
    // 반영
    // =========================================================================

    private void upsertDepts(List<EhrDept> depts) {
        for (EhrDept d : depts) {
            Dept dept = deptRepo.findById(d.deptCode()).orElseGet(() -> {
                Dept n = new Dept();
                n.setDeptCode(d.deptCode());
                return n;
            });
            dept.setDeptName(d.deptName());
            dept.setParentDeptCode(d.parentDeptCode());
            dept.setActive(d.active());
            deptRepo.save(dept);
        }
    }

    /** 인사 정보 스냅샷 (change_log JSON) */
    private record Snapshot(String name, String email, String deptCode, String deptName, String rankName,
                            String positionCode, boolean deptHead, String status) {
        static Snapshot of(AppUser u) {
            return new Snapshot(u.getDisplayName(), u.getEmail(), u.getDeptCode(), u.getDept(), u.getRankName(),
                u.getPositionCode(), u.isDeptHead(), u.getEmploymentStatus());
        }

        /** {@link #copy}를 적용한 뒤의 모습 (u는 바꾸지 않는다) */
        static Snapshot target(EhrEmployee e, AppUser u) {
            return new Snapshot(e.name(), emailAfter(e, u), e.deptCode(), e.deptName(), e.rankName(),
                e.positionCode(), e.deptHead(), e.status().name());
        }
    }

    /** e-HR 메일이 비면 기존 값을 둔다 */
    private static String emailAfter(EhrEmployee e, AppUser u) {
        return e.email() != null ? e.email() : (u.getEmail() != null ? u.getEmail() : "");
    }

    /**
     * dry-run용: {@link #applyEmployee}가 낼 결과를 DB를 바꾸지 않고 계산한다.
     * 분류 기준(생성·갱신·회수·부서 이동)은 applyEmployee와 같아야 한다 (테스트로 맞춘다).
     */
    private Outcome plan(EhrEmployee e) {
        Optional<AppUser> found = findUser(e);
        if (found.isEmpty()) {
            return Outcome.CREATED;
        }
        AppUser u = found.get();
        Snapshot before = Snapshot.of(u);
        Snapshot after = Snapshot.target(e, u);
        if (before.equals(after)) {
            return Outcome.UNCHANGED;
        }
        Outcome o = new Outcome(false, true, false, false);
        if ("ACTIVE".equals(before.status()) && !"ACTIVE".equals(after.status())) {
            o = o.withRevoked();
        }
        if (!Objects.equals(before.deptCode(), after.deptCode())) {
            o = o.withDeptChanged();
        }
        return o;
    }

    private <T> T runReadOnly(java.util.function.Supplier<T> work) {
        TransactionTemplate ro = new TransactionTemplate(Objects.requireNonNull(tx.getTransactionManager()));
        ro.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        ro.setReadOnly(true);
        return ro.execute(s -> work.get());
    }

    private Outcome applyEmployee(Long runId, EhrEmployee e, LocalDate today) {
        Optional<AppUser> found = findUser(e);
        OffsetDateTime now = OffsetDateTime.now(clock);

        if (found.isEmpty()) {
            AppUser u = new AppUser();
            u.setUsername(e.loginId() != null ? e.loginId() : e.empNo());
            u.setEmpNo(e.empNo());
            copy(e, u);
            u.setEhrSyncedAt(now);
            userRepo.saveAndFlush(u);   // 제약 위반을 이 사용자의 트랜잭션 안에서 드러낸다
            log(runId, u, "CREATED", null, Snapshot.of(u));
            return Outcome.CREATED;
        }

        AppUser u = found.get();
        if (u.getEmpNo() == null) {
            u.setEmpNo(e.empNo());      // loginId로 매칭된 기존 계정에 사번 연결
        }
        Snapshot before = Snapshot.of(u);
        String oldDeptName = u.getDept();
        copy(e, u);
        u.setEhrSyncedAt(now);
        Snapshot after = Snapshot.of(u);
        userRepo.saveAndFlush(u);

        if (before.equals(after)) {
            return Outcome.UNCHANGED;
        }

        Outcome o = new Outcome(false, true, false, false);
        // 재직상태를 먼저 처리한다: 같은 회차에 부서 이동 + 퇴사가 오면 "권한 유지" 알림을 보내면 안 된다
        boolean revoked = false;
        if (!Objects.equals(before.status(), after.status())) {
            log(runId, u, "STATUS_CHANGED", before, after);
            if ("ACTIVE".equals(before.status()) && !"ACTIVE".equals(after.status())) {
                revoke(u, before.status(), after.status(), today);
                o = o.withRevoked();
                revoked = true;
            }
            // 복직(→ ACTIVE)은 참여를 되살리지 않는다 (D4)
        }
        if (!Objects.equals(before.deptCode(), after.deptCode())) {
            log(runId, u, "DEPT_CHANGED", before, after);
            if (!revoked) {
                notifyDeptChange(u, oldDeptName, u.getDept(), today);
            }
            o = o.withDeptChanged();
        }
        if (!Objects.equals(before.positionCode(), after.positionCode()) || before.deptHead() != after.deptHead()) {
            log(runId, u, "POSITION_CHANGED", before, after);
        }
        if (!Objects.equals(before.name(), after.name()) || !Objects.equals(before.email(), after.email())
                || !Objects.equals(before.rankName(), after.rankName())
                || (Objects.equals(before.deptCode(), after.deptCode()) && !Objects.equals(before.deptName(), after.deptName()))) {
            log(runId, u, "PROFILE_CHANGED", before, after);
        }
        return o;
    }

    private static void copy(EhrEmployee e, AppUser u) {
        u.setDisplayName(e.name());
        u.setEmail(emailAfter(e, u));
        u.setDeptCode(e.deptCode());
        u.setDept(e.deptName());
        u.setRankName(e.rankName());
        u.setPositionCode(e.positionCode());
        u.setDeptHead(e.deptHead());
        u.setEmploymentStatus(e.status().name());
    }

    private Optional<AppUser> findUser(EhrEmployee e) {
        Optional<AppUser> byEmpNo = userRepo.findByEmpNo(e.empNo());
        if (byEmpNo.isPresent() || e.loginId() == null) {
            return byEmpNo;
        }
        // 사번이 아직 없는 기존 계정만 loginId로 연결한다 (다른 사번에 붙은 계정을 가로채지 않음)
        return userRepo.findByUsername(e.loginId()).filter(u -> u.getEmpNo() == null);
    }

    // -------------------------------------------------------------------------
    // 퇴사·휴직 → 권한 회수
    // -------------------------------------------------------------------------

    private void revoke(AppUser u, String fromStatus, String toStatus, LocalDate today) {
        String label = EmploymentStatus.valueOf(toStatus).label();
        String reason = "e-HR 재직상태 변경: " + fromStatus + " → " + toStatus;

        // 투입 예정인 참여까지 끝낸다 (재입사 후 예전 예정 참여가 되살아나지 않게)
        for (ProjectMember m : memberRepo.findNotEndedByUserId(u.getUserId(), today)) {
            Project p = m.getProject();
            Map<String, Object> before = memberState(u, m);
            // 아직 투입 전이면 이탈일 = 투입일(기간 0)로 두고 "투입 예정 취소"로 남긴다 (left_at < joined_at 방지)
            boolean notStarted = m.getJoinedAt() != null && m.getJoinedAt().isAfter(today);
            m.setLeftAt(notStarted ? m.getJoinedAt() : today);
            memberRepo.saveAndFlush(m);
            historyRecorder.recordAuto(p.getProjectId(), "MEMBER_CHANGED",
                u.getDisplayName() + (notStarted ? " 투입 예정 취소" : " 참여 종료") + " (e-HR: " + label + ")",
                before, memberState(u, m), reason, "MEMBER", m.getMemberId());
            if (notStarted) {
                continue;   // 시작 전 참여는 PM 공백 판정 대상이 아니다
            }

            if ("PM".equals(m.getRole())
                    && memberRepo.findActiveByProjectAndRole(p.getProjectId(), "PM", today).isEmpty()) {
                notificationService.send(escalation(p, u.getUserId()), p.getProjectId(), "PM_REVOKED",
                    "'" + p.getName() + "' 사업의 PM " + u.getDisplayName() + "님이 " + label
                        + " 처리되어 PM이 없습니다. 새 PM을 지정해 주세요.");
            }
        }
    }

    private static Map<String, Object> memberState(AppUser u, ProjectMember m) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("userId", u.getUserId());
        s.put("name", u.getDisplayName());
        s.put("role", m.getRole());
        s.put("leftAt", m.getLeftAt() == null ? null : m.getLeftAt().toString());
        return s;
    }

    // -------------------------------------------------------------------------
    // 부서 이동 → PM 알림 (권한은 그대로)
    // -------------------------------------------------------------------------

    private void notifyDeptChange(AppUser u, String fromDept, String toDept, LocalDate today) {
        String who = u.getDisplayName() + "(" + u.getEmpNo() + ")";
        for (ProjectMember m : memberRepo.findActiveByUserId(u.getUserId(), today)) {
            Project p = m.getProject();
            List<Long> recipients = memberRepo.findActiveByProjectAndRole(p.getProjectId(), "PM", today).stream()
                .map(ProjectMember::getUserId)
                .filter(id -> !id.equals(u.getUserId()))
                .toList();
            if (recipients.isEmpty()) {
                recipients = escalation(p, u.getUserId());
            }
            notificationService.send(recipients, p.getProjectId(), "MEMBER_DEPT_CHANGED",
                "'" + p.getName() + "' 참여자 " + who + " 부서 변경: " + fromDept + " → " + toDept
                    + ". 참여 권한은 유지됩니다. 계속 참여할지 확인해 주세요.");
        }
    }

    /** PM 다음 단계 수신자: 주관 부서 팀장, 없으면 PMO. 당사자는 뺀다. */
    private List<Long> escalation(Project p, Long excludeUserId) {
        List<Long> heads = p.getOwnerDeptCode() == null ? List.of()
            : userRepo.findByDeptCodeAndDeptHeadTrueAndEmploymentStatus(p.getOwnerDeptCode(), "ACTIVE").stream()
                .map(AppUser::getUserId).filter(id -> !id.equals(excludeUserId)).toList();
        if (!heads.isEmpty()) {
            return heads;
        }
        return roleRepo.findActiveUserIdsByRole("PMO").stream().filter(id -> !id.equals(excludeUserId)).toList();
    }

    // =========================================================================
    // 이력·집계
    // =========================================================================

    private void log(Long runId, AppUser u, String type, Snapshot before, Snapshot after) {
        EhrChangeLog l = new EhrChangeLog();
        l.setRunId(runId);
        l.setUserId(u.getUserId());
        l.setChangeType(type);
        l.setBeforeState(before == null ? null : objectMapper.writeValueAsString(before));
        l.setAfterState(after == null ? null : objectMapper.writeValueAsString(after));
        changeLogRepo.save(l);
    }

    private long countUnmatched(List<EhrEmployee> employees) {
        Set<String> empNos = employees.stream().map(EhrEmployee::empNo).collect(Collectors.toSet());
        return userRepo.findAll().stream().filter(u -> u.getEmpNo() == null || !empNos.contains(u.getEmpNo())).count();
    }

    private record Outcome(boolean created, boolean updated, boolean revoked, boolean deptChanged) {
        static final Outcome CREATED = new Outcome(true, false, false, false);
        static final Outcome UNCHANGED = new Outcome(false, false, false, false);

        Outcome withRevoked() { return new Outcome(created, updated, true, deptChanged); }
        Outcome withDeptChanged() { return new Outcome(created, updated, revoked, true); }
    }

    private static final class Counts {
        final int fetched;
        int created, updated, revoked, deptChanged, failed;

        Counts(int fetched) { this.fetched = fetched; }

        void add(Outcome o) {
            if (o.created()) created++;
            if (o.updated()) updated++;
            if (o.revoked()) revoked++;
            if (o.deptChanged()) deptChanged++;
        }
    }

    private static Counts counts(int fetched) {
        return new Counts(fetched);
    }

    private EhrSyncRunResponse finish(Long runId, String status, Counts c, String message) {
        return tx.execute(s -> {
            EhrSyncRun r = runRepo.findById(runId).orElseThrow();
            r.setStatus(status);
            r.setFinishedAt(OffsetDateTime.now(clock));
            r.setMessage(message);
            if (c != null) {
                r.setFetchedCount(c.fetched);
                if ("SUCCESS".equals(status)) {
                    r.setCreatedCount(c.created);
                    r.setUpdatedCount(c.updated);
                    r.setRevokedCount(c.revoked);
                    r.setDeptChangedCount(c.deptChanged);
                    r.setFailedCount(c.failed);
                }
            }
            return EhrSyncRunResponse.of(runRepo.save(r));
        });
    }
}
