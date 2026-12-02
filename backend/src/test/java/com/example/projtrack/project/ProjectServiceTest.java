package com.example.projtrack.project;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.history.domain.Issue;
import com.example.projtrack.history.domain.TimelineEvent;
import com.example.projtrack.history.repository.IssueRepository;
import com.example.projtrack.history.repository.TimelineEventRepository;
import com.example.projtrack.nas.InvalidNasPathException;
import com.example.projtrack.nas.repository.ProjectFolderRepository;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.dto.CreateProjectRequest;
import com.example.projtrack.project.repository.ProjectRepository;
import com.example.projtrack.wbs.domain.Milestone;
import com.example.projtrack.wbs.repository.MilestoneRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.project.repository.ProjectMemberRepository;
import com.example.projtrack.support.AuthFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.springframework.security.access.AccessDeniedException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class ProjectServiceTest {

    @Autowired ProjectService projectService;
    @Autowired ProjectRepository projectRepo;
    @Autowired TimelineEventRepository eventRepo;
    @Autowired IssueRepository issueRepo;
    @Autowired MilestoneRepository milestoneRepo;
    @Autowired ProjectFolderRepository folderRepo;
    @Autowired ProjectMemberRepository memberRepo;
    @Autowired AppUserRepository userRepo;
    @PersistenceContext EntityManager em;

    AppUser me;

    @BeforeEach
    void login() {
        // 트랜잭션 테스트에서는 롤백되고, NOT_SUPPORTED 테스트에서는 커밋된다 (해당 테스트가 직접 지운다)
        me = userRepo.save(AuthFixture.newUser("project-tester", "D300", false, "ACTIVE"));
        AuthFixture.loginAs(me);
    }

    @AfterEach
    void logout() {
        AuthFixture.logout();
    }

    private static ProjectService.ProjectSummaryData find(List<ProjectService.ProjectSummaryData> list, Project p) {
        return list.stream().filter(d -> d.project().getProjectId().equals(p.getProjectId()))
            .findFirst().orElseThrow();
    }

    // =========================================================================

    @Test
    @DisplayName("getHome: 최근 이벤트·열린 이슈 수·다음 마일스톤·상태 신호 포함")
    void getHome_returnsAggregatedData() {
        Project p = project("홈 테스트 사업");
        em.persist(p);
        AuthFixture.member(em, p, me, "MEMBER");
        em.flush();

        // 타임라인 이벤트 3건
        for (int i = 1; i <= 3; i++) {
            TimelineEvent ev = event(p, LocalDate.of(2026, 1, i), "EVT");
            em.persist(ev);
        }

        // HIGH 열린 이슈 2건, CLOSED 1건
        em.persist(issue(p, "HIGH", "OPEN"));
        em.persist(issue(p, "HIGH", "OPEN"));
        em.persist(issue(p, "HIGH", "CLOSED"));

        // 마일스톤: 과거 완료 1건, 미래 미완료 1건
        em.persist(milestone(p, LocalDate.of(2025, 12, 1), "DONE"));
        em.persist(milestone(p, LocalDate.of(2027, 6, 1), "PENDING"));
        em.flush();

        ProjectService.ProjectHomeData home = projectService.getHome(p.getProjectId());

        // 최근 이벤트 ≤ 5
        assertThat(home.recentEvents()).hasSize(3);
        // 열린 이슈 수 (CLOSED 제외) = 2
        assertThat(home.openIssueCount()).isEqualTo(2);
        // 다음 마일스톤 = 2027-06-01
        assertThat(home.nextMilestone()).isNotNull();
        assertThat(home.nextMilestone().getPlannedDate()).isEqualTo(LocalDate.of(2027, 6, 1));
        // 상태 신호: HIGH OPEN 이슈 있으므로 CAUTION 이상
        assertThat(home.statusSignal().status()).isNotEqualTo("NORMAL");
        assertThat(home.statusSignal().reasons()).isNotEmpty();
    }

    // =========================================================================
    // listProjectSummaries — 권한 필터 + 기밀 마스킹
    // =========================================================================

    @Test
    @DisplayName("목록: 참여 사업만 보이고, 비참여 사업은 빠진다")
    void list_onlyVisibleProjects() {
        Project mine = AuthFixture.project(em, "가상 내 사업", "INTERNAL", "NORMAL", "D100");
        Project others = AuthFixture.project(em, "가상 남의 사업", "INTERNAL", "NORMAL", "D900");
        AuthFixture.member(em, mine, me, "MEMBER");

        List<Long> ids = projectService.listProjectSummaries().stream()
            .map(d -> d.project().getProjectId()).toList();

        assertThat(ids).contains(mine.getProjectId()).doesNotContain(others.getProjectId());
    }

    @Test
    @DisplayName("목록: 비참여자에게는 아무 사업도 보이지 않는다")
    void list_outsiderSeesNothing() {
        AuthFixture.project(em, "가상 사업", "INTERNAL", "NORMAL", "D100");
        AuthFixture.loginAs(AuthFixture.activeUser(em, "outsider", "D777"));

        assertThat(projectService.listProjectSummaries()).isEmpty();
    }

    @Test
    @DisplayName("목록: 기밀 사업 — 소관 팀장에게 이름·상태만 (사유·진척률·이슈 수·마일스톤 없음)")
    void list_secretMaskedForDeptHead() {
        Project secret = AuthFixture.project(em, "가상 기밀 사업", "INTERNAL", "SECRET", "D100");
        AuthFixture.member(em, secret, me, "PM");
        em.persist(issue(secret, "HIGH", "OPEN"));                       // 사유가 생기는 조건
        em.persist(milestone(secret, LocalDate.of(2099, 1, 1), "PENDING"));
        em.flush();

        // 참여자: 전체
        var forMember = find(projectService.listProjectSummaries(), secret);
        assertThat(forMember.masked()).isFalse();
        assertThat(forMember.statusSignal().reasons()).isNotEmpty();

        // 소관 팀장(비참여): 마스킹
        AuthFixture.loginAs(AuthFixture.user(em, "head", "D100", true, "ACTIVE"));
        var forHead = find(projectService.listProjectSummaries(), secret);
        assertThat(forHead.masked()).isTrue();
        assertThat(forHead.project().getName()).isEqualTo("가상 기밀 사업");
        assertThat(forHead.statusSignal().status()).isEqualTo(forMember.statusSignal().status());
        assertThat(forHead.statusSignal().reasons()).isEmpty();
        assertThat(forHead.progress()).isNull();
        assertThat(forHead.openIssueCount()).isNull();
        assertThat(forHead.nextMilestone()).isNull();

        // 무관한 사용자: 목록에도 없음
        AuthFixture.loginAs(AuthFixture.activeUser(em, "unrelated", "D100"));
        assertThat(projectService.listProjectSummaries())
            .noneMatch(d -> d.project().getProjectId().equals(secret.getProjectId()));
    }

    @Test
    @DisplayName("사업 홈: 기밀 사업 비참여 팀장 → AccessDeniedException(403)")
    void getHome_secretDeniedForDeptHead() {
        Project secret = AuthFixture.project(em, "가상 기밀 사업", "INTERNAL", "SECRET", "D100");
        AuthFixture.loginAs(AuthFixture.user(em, "head", "D100", true, "ACTIVE"));

        assertThatThrownBy(() -> projectService.getHome(secret.getProjectId()))
            .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("사업 홈: 비참여자 → AccessDeniedException(403)")
    void getHome_nonMemberDenied() {
        Project p = AuthFixture.project(em, "가상 사업", "INTERNAL", "NORMAL", "D100");
        AuthFixture.loginAs(AuthFixture.activeUser(em, "outsider", "D777"));

        assertThatThrownBy(() -> projectService.getHome(p.getProjectId()))
            .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("createProject: 등록자가 PM으로 자동 등록되고 주관 부서 = 등록자 부서 (D3)")
    void createProject_creatorBecomesPm() {
        var data = projectService.createProject(request(null, null));
        Long id = data.project().getProjectId();

        assertThat(projectRepo.findById(id).orElseThrow().getOwnerDeptCode()).isEqualTo("D300");
        assertThat(memberRepo.findByProjectProjectIdAndUserId(id, me.getUserId()))
            .singleElement().satisfies(m -> assertThat(m.getRole()).isEqualTo("PM"));
        // 등록 직후 본인 목록에 나온다
        assertThat(projectService.listProjectSummaries())
            .anyMatch(d -> d.project().getProjectId().equals(id));
    }

    @Test
    @DisplayName("createProject: 퇴사자는 등록 불가 → AccessDeniedException")
    void createProject_retiredDenied() {
        AuthFixture.loginAs(AuthFixture.user(em, "retired", "D300", false, "RETIRED"));
        assertThatThrownBy(() -> projectService.createProject(request(null, null)))
            .isInstanceOf(AccessDeniedException.class);
    }

    // =========================================================================
    // createProject — 증적자료 폴더 (선택)
    // =========================================================================

    @Test
    @DisplayName("createProject: 증적자료 경로 없음 → 사업만 생성, 폴더 없음")
    void createProject_withoutEvidenceFolder() {
        var data = projectService.createProject(request(null, null));

        Long id = data.project().getProjectId();
        assertThat(projectRepo.findById(id)).isPresent();
        assertThat(folderRepo.findByProjectProjectIdOrderBySortOrderAsc(id)).isEmpty();
    }

    @Test
    @DisplayName("createProject: 증적자료 경로·이름 입력 → 폴더 1건 함께 등록")
    void createProject_withEvidenceFolder() {
        var data = projectService.createProject(request("감사 증적", " /mnt/nas/가상사업/증적자료 "));

        var folders = folderRepo.findByProjectProjectIdOrderBySortOrderAsc(data.project().getProjectId());
        assertThat(folders).singleElement().satisfies(f -> {
            assertThat(f.getLabel()).isEqualTo("감사 증적");
            assertThat(f.getNasPath()).isEqualTo("/mnt/nas/가상사업/증적자료");
        });
    }

    @Test
    @DisplayName("createProject: 경로만 있고 폴더 이름 없음 → IllegalArgumentException(400)")
    void createProject_pathWithoutLabel_rejected() {
        assertThatThrownBy(() -> projectService.createProject(request("  ", "/mnt/nas/가상사업/증적자료")))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("createProject: 허용 루트 밖 경로 → InvalidNasPathException, 사업 등록도 롤백")
    void createProject_pathOutsideAllowedRoots_rollsBack() {
        AppUser committed = me;
        long before = projectRepo.count();
        long membersBefore = memberRepo.count();
        try {
            assertThatThrownBy(() -> projectService.createProject(request("증적자료", "/etc/가상사업")))
                .isInstanceOf(InvalidNasPathException.class);

            assertThat(projectRepo.count()).isEqualTo(before);
            assertThat(memberRepo.count()).isEqualTo(membersBefore);
        } finally {
            userRepo.delete(committed);
        }
    }

    @Test
    @DisplayName("사업 홈 최근 동향: 중요도 0(카드 정방향 이동)은 빼고, 미갱신 판정에는 반영")
    void home_recentEventsExcludeRoutine() {
        Project p = project("가상 중요도 사업");
        em.persist(p);
        AuthFixture.member(em, p, me, "MEMBER");
        TimelineEvent routine = event(p, LocalDate.now(), "STATUS_CHANGED");
        routine.setImportance(0);
        em.persist(routine);
        TimelineEvent normal = event(p, LocalDate.now().minusDays(20), "SCHEDULE_CHANGED");
        normal.setImportance(1);
        em.persist(normal);
        em.flush();

        var home = projectService.getHome(p.getProjectId());

        assertThat(home.recentEvents()).extracting(TimelineEvent::getType).containsExactly("SCHEDULE_CHANGED");
        // 마지막 활동(오늘 카드 이동) 기준이라 14일 미갱신 경고가 없다
        assertThat(home.statusSignal().reasons()).noneMatch(r -> r.contains("미갱신"));
    }

    // =========================================================================
    // 헬퍼
    // =========================================================================

    private CreateProjectRequest request(String folderLabel, String folderPath) {
        return new CreateProjectRequest("가상 등록 테스트 사업", "INTERNAL", null, null, null, null,
            folderLabel, folderPath);
    }

    private Project project(String name) {
        Project p = new Project();
        p.setName(name);
        p.setType("INTERNAL");
        return p;
    }

    private TimelineEvent event(Project p, LocalDate date, String type) {
        TimelineEvent e = new TimelineEvent();
        e.setProject(p);
        e.setEventDate(date);
        e.setType(type);
        e.setSummary("테스트 이벤트");
        return e;
    }

    private Issue issue(Project p, String grade, String status) {
        Issue i = new Issue();
        i.setProject(p);
        i.setTitle("테스트 이슈");
        i.setGrade(grade);
        i.setStatus(status);
        i.setOccurredAt(LocalDate.of(2026, 1, 1));
        return i;
    }

    private Milestone milestone(Project p, LocalDate plannedDate, String status) {
        Milestone m = new Milestone();
        m.setProject(p);
        m.setName("테스트 마일스톤");
        m.setPlannedDate(plannedDate);
        m.setStatus(status);
        return m;
    }
}
