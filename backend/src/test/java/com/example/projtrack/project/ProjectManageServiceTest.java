package com.example.projtrack.project;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.collab.CommentService;
import com.example.projtrack.history.IssueService;
import com.example.projtrack.mywork.MyWorkService;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.dto.UpdateProjectRequest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 사업 정보 수정·보관(종료) (slice-admin.md §B, 결정 A-2·A-6) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class ProjectManageServiceTest {

    @Autowired ProjectManageService manage;
    @Autowired ProjectService projects;
    @Autowired IssueService issues;
    @Autowired CommentService comments;
    @Autowired MyWorkService myWork;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;
    @PersistenceContext EntityManager em;

    Project p;
    AppUser pm;
    AppUser dev;
    AppUser pmo;
    AppUser outsider;
    LocalDate today;

    @BeforeEach
    void setUp() {
        today = LocalDate.now(clock);
        jdbc.update("INSERT INTO dept (dept_code, dept_name, created_by, updated_by) VALUES ('D741', '가상 1팀', 't', 't'), ('D742', '가상 2팀', 't', 't') ON CONFLICT DO NOTHING");
        p = project(em, "가상 관리 사업", "INTERNAL", "NORMAL", "D741");
        p.setStartDate(today.minusMonths(1));
        p.setEndDate(today.plusMonths(6));
        pm = activeUser(em, "mpm", "D741");
        dev = activeUser(em, "mdev", "D741");
        pmo = user(em, "mpmo", "D999", false, "ACTIVE", "PMO");
        outsider = activeUser(em, "mout", "D999");
        member(em, p, pm, "PM");
        member(em, p, dev, "MEMBER");
        em.flush();
        loginAs(pm);
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private Long id() {
        return p.getProjectId();
    }

    private List<Map<String, Object>> events(String type) {
        return jdbc.queryForList("SELECT summary, reason, importance FROM timeline_event WHERE project_id = ? AND type = ? ORDER BY event_id",
            id(), type);
    }

    private long audits(String action) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE project_id = ? AND action = ?", Long.class, id(), action);
    }

    private static UpdateProjectRequest req(LocalDate start, LocalDate end, String level, String dept, String reason) {
        return new UpdateProjectRequest(null, null, null, start, end, null, null, level, dept, reason);
    }

    @Nested
    @DisplayName("사업 정보 수정")
    class Update {

        @Test
        @DisplayName("이름·요약은 사유 없이, 기록 없음. 단계 변경은 PHASE_CHANGED")
        void plainFields() {
            manage.update(id(), new UpdateProjectRequest("가상 관리 사업 2", "실행", "요약", null, null, null, null, null, null, null));
            em.flush(); em.clear();
            Project after = em.find(Project.class, id());
            assertThat(after.getName()).isEqualTo("가상 관리 사업 2");
            assertThat(after.getSummary()).isEqualTo("요약");
            assertThat(events("PHASE_CHANGED")).singleElement()
                .satisfies(e -> assertThat(e.get("summary")).isEqualTo("단계: 미정 → 실행"));
            assertThat(events("SCHEDULE_CHANGED")).isEmpty();
        }

        @Test
        @DisplayName("기간 변경은 사유 필수, SCHEDULE_CHANGED")
        void period() {
            LocalDate newEnd = today.plusMonths(9);
            assertThatThrownBy(() -> manage.update(id(), req(null, newEnd, null, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> manage.update(id(), req(today.plusYears(1), null, null, null, "x")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("종료일");

            manage.update(id(), req(null, newEnd, null, null, "협약 연장"));
            assertThat(events("SCHEDULE_CHANGED")).singleElement().satisfies(e -> {
                assertThat((String) e.get("summary")).startsWith("사업 기간: ").endsWith(newEnd.toString());
                assertThat(e.get("reason")).isEqualTo("협약 연장");
            });
        }

        @Test
        @DisplayName("보안등급 변경은 사유 필수, PROJECT_UPDATED + 감사 로그 SECURITY_CHANGED")
        void securityLevel() {
            assertThatThrownBy(() -> manage.update(id(), req(null, null, "CONFIDENTIAL", null, null)))
                .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> manage.update(id(), req(null, null, "TOP", null, "x")))
                .isInstanceOf(IllegalArgumentException.class);

            manage.update(id(), req(null, null, "CONFIDENTIAL", null, "대외 협력 정보 포함"));
            assertThat(events("PROJECT_UPDATED")).singleElement()
                .satisfies(e -> assertThat(e.get("summary")).isEqualTo("사업 정보 변경: 보안등급 일반 → 대외비"));
            assertThat(audits("SECURITY_CHANGED")).isEqualTo(1);
        }

        @Test
        @DisplayName("주관 부서 변경은 사유 필수, 없는 부서는 400")
        void ownerDept() {
            assertThatThrownBy(() -> manage.update(id(), req(null, null, null, "D742", null)))
                .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> manage.update(id(), req(null, null, null, "NOPE", "x")))
                .isInstanceOf(IllegalArgumentException.class);
            manage.update(id(), req(null, null, null, "D742", "조직 개편"));
            assertThat(events("PROJECT_UPDATED")).singleElement()
                .satisfies(e -> assertThat(e.get("summary")).isEqualTo("사업 정보 변경: 주관 부서 가상 1팀 → 가상 2팀"));
        }

        @Test
        @DisplayName("참여자(MEMBER)·비참여자는 403, PMO는 가능(감사 MANAGE)")
        void permission() {
            loginAs(dev);
            assertThatThrownBy(() -> manage.update(id(), req(null, null, null, null, null)))
                .isInstanceOf(AccessDeniedException.class);
            loginAs(outsider);
            assertThatThrownBy(() -> manage.update(id(), req(null, null, null, null, null)))
                .isInstanceOf(AccessDeniedException.class);
            loginAs(pmo);
            manage.update(id(), new UpdateProjectRequest("PMO 수정", null, null, null, null, null, null, null, null, null));
            assertThat(audits("MANAGE")).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("보관(종료)")
    class Archive {

        @Test
        @DisplayName("PM이 사유와 함께 보관 → 이벤트(중요도 2), 이후 쓰기·관리·댓글 거부, 조회는 된다")
        void archiveMakesReadOnly() {
            assertThatThrownBy(() -> manage.archive(id(), " ")).isInstanceOf(IllegalArgumentException.class);
            manage.archive(id(), "사업 종료");
            em.flush(); em.clear();

            assertThat(events("PROJECT_ARCHIVED")).singleElement().satisfies(e -> {
                assertThat(e.get("reason")).isEqualTo("사업 종료");
                assertThat(((Number) e.get("importance")).intValue()).isEqualTo(2);
            });
            var home = projects.getHome(id());
            assertThat(home.project().isArchived()).isTrue();
            assertThat(home.meta().canManage()).isFalse();

            assertThatThrownBy(() -> issues.create(id(), "가상 이슈", "LOW", null, null, null, null))
                .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> manage.update(id(), req(null, null, null, null, null)))
                .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> manage.archive(id(), "다시"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("이미 보관");
            assertThatThrownBy(() -> comments.create(id(), "PROJECT", id(), null, "댓글"))
                .isInstanceOf(AccessDeniedException.class);
        }

        @Test
        @DisplayName("대시보드·내 업무에서 기본 제외, includeArchived면 포함")
        void hiddenFromLists() {
            manage.archive(id(), "사업 종료");
            assertThat(projects.listProjectSummaries()).noneMatch(d -> d.project().getProjectId().equals(id()));
            assertThat(projects.listProjectSummaries(true)).anyMatch(d -> d.project().getProjectId().equals(id()));
            assertThat(myWork.myWork().pmRisks()).noneMatch(r -> r.projectId().equals(id()));
        }

        @Test
        @DisplayName("참여자(MEMBER)는 보관 403, 기밀 사업은 PMO가 보관할 수 없다")
        void archivePermission() {
            loginAs(dev);
            assertThatThrownBy(() -> manage.archive(id(), "x")).isInstanceOf(AccessDeniedException.class);
            loginAs(outsider);
            assertThatThrownBy(() -> manage.archive(id(), "x")).isInstanceOf(AccessDeniedException.class);

            Project secret = project(em, "가상 기밀 관리 사업", "INTERNAL", "SECRET", "D741");
            loginAs(pmo);
            assertThatThrownBy(() -> manage.archive(secret.getProjectId(), "x")).isInstanceOf(AccessDeniedException.class);
        }

        @Test
        @DisplayName("보관 해제는 PMO만(사유 필수), PM은 403. 해제하면 다시 쓸 수 있다")
        void unarchive() {
            manage.archive(id(), "사업 종료");
            assertThatThrownBy(() -> manage.unarchive(id(), "되돌림")).isInstanceOf(AccessDeniedException.class);

            loginAs(pmo);
            assertThatThrownBy(() -> manage.unarchive(id(), "")).isInstanceOf(IllegalArgumentException.class);
            manage.unarchive(id(), "후속 과제 연장");
            assertThat(events("PROJECT_UNARCHIVED")).hasSize(1);
            assertThatThrownBy(() -> manage.unarchive(id(), "또")).isInstanceOf(IllegalArgumentException.class);

            loginAs(pm);
            issues.create(id(), "가상 이슈", "LOW", null, null, null, null);
        }

        @Test
        @DisplayName("PMO는 기밀 사업도 보관 해제할 수 있다 (감사 MANAGE)")
        void unarchiveSecretByPmo() {
            Project secret = project(em, "가상 기밀 보관 사업", "INTERNAL", "SECRET", "D741");
            member(em, secret, pm, "PM");
            manage.archive(secret.getProjectId(), "종료");
            loginAs(pmo);
            manage.unarchive(secret.getProjectId(), "재개");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE project_id = ? AND action = 'MANAGE'",
                Long.class, secret.getProjectId())).isEqualTo(1);
        }
    }
}
