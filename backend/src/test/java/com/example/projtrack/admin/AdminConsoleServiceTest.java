package com.example.projtrack.admin;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.project.ProjectManageService;
import com.example.projtrack.project.domain.Project;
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

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 관리자 콘솔: 전체 사업 표(PMO), 감사 로그 조회(SYS_ADMIN) (slice-admin.md §B·§D, 결정 A-4·A-5) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class AdminConsoleServiceTest {

    @Autowired AdminProjectService adminProjects;
    @Autowired AuditLogQueryService auditLogs;
    @Autowired ProjectManageService manage;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;
    @PersistenceContext EntityManager em;

    AppUser pm;
    AppUser pmo;
    AppUser admin;
    Project normal;
    Project noPm;
    Project secret;
    LocalDate today;

    @BeforeEach
    void setUp() {
        today = LocalDate.now(clock);
        pm = activeUser(em, "apm", "D751");
        pmo = user(em, "apmo", "D999", false, "ACTIVE", "PMO");
        admin = user(em, "aadm", "D999", false, "ACTIVE", "SYS_ADMIN");
        normal = project(em, "가상 콘솔 사업 A", "GOV", "NORMAL", "D751");
        noPm = project(em, "가상 콘솔 사업 B", "INTERNAL", "NORMAL", "D751");
        secret = project(em, "가상 콘솔 기밀 사업", "INTERNAL", "SECRET", "D751");
        member(em, normal, pm, "PM");
        member(em, secret, pm, "PM");
        em.flush();
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private AdminProjectRow find(java.util.List<AdminProjectRow> rows, Project p) {
        return rows.stream().filter(r -> r.projectId().equals(p.getProjectId())).findFirst().orElseThrow();
    }

    @Nested
    @DisplayName("전체 사업 표")
    class Projects {

        @Test
        @DisplayName("PMO만 (SYS_ADMIN·일반 사용자 403)")
        void pmoOnly() {
            loginAs(admin);
            assertThatThrownBy(() -> adminProjects.list(null, null, null)).isInstanceOf(AccessDeniedException.class);
            loginAs(pm);
            assertThatThrownBy(() -> adminProjects.list(null, null, null)).isInstanceOf(AccessDeniedException.class);
        }

        @Test
        @DisplayName("PM 목록·PM 없음, 기밀은 마스킹 행(관리 불가), 목록 조회는 감사 로그 없음")
        void rows() {
            loginAs(pmo);
            var rows = adminProjects.list("가상 콘솔", null, null);
            assertThat(find(rows, normal).pms()).extracting(AdminProjectRow.PmRef::userId).containsExactly(pm.getUserId());
            assertThat(find(rows, normal).canManage()).isTrue();
            assertThat(find(rows, noPm).pms()).isEmpty();
            var s = find(rows, secret);
            assertThat(s.masked()).isTrue();
            assertThat(s.type()).isNull();
            assertThat(s.pms()).isEmpty();
            assertThat(s.canManage()).isFalse();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE actor_user_id = ?", Long.class,
                pmo.getUserId())).isZero();
        }

        @Test
        @DisplayName("유형·보관 필터")
        void filters() {
            loginAs(pmo);
            manage.archive(noPm.getProjectId(), "가상 종료");
            assertThat(adminProjects.list("가상 콘솔", "GOV", null)).extracting(AdminProjectRow::projectId)
                .containsExactly(normal.getProjectId());
            assertThat(adminProjects.list("가상 콘솔", null, null)).extracting(AdminProjectRow::projectId)
                .doesNotContain(noPm.getProjectId());
            var archived = adminProjects.list("가상 콘솔", null, "archived");
            assertThat(archived).extracting(AdminProjectRow::projectId).containsExactly(noPm.getProjectId());
            assertThat(archived.getFirst().canManage()).isFalse();
            assertThat(adminProjects.list("가상 콘솔", null, "all")).hasSize(3);
            assertThatThrownBy(() -> adminProjects.list(null, null, "x")).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("감사 로그 조회")
    class AuditLogs {

        @BeforeEach
        void seedLogs() {
            jdbc.update("""
                INSERT INTO audit_log (occurred_at, actor_user_id, actor_username, action, project_id, basis, target, created_by, updated_by)
                VALUES (now() - interval '1 hour', ?, ?, 'READ', ?, 'PMO', 'GET /api/v1/projects/1', 't', 't'),
                       (now() - interval '2 hour', ?, ?, 'ROLE_CHANGED', NULL, NULL, NULL, 't', 't')""",
                pmo.getUserId(), pmo.getUsername(), normal.getProjectId(), admin.getUserId(), admin.getUsername());
        }

        @Test
        @DisplayName("SYS_ADMIN만 (PMO 403)")
        void sysAdminOnly() {
            loginAs(pmo);
            assertThatThrownBy(() -> auditLogs.search(today, today, null, null, null, 0, 50))
                .isInstanceOf(AccessDeniedException.class);
        }

        @Test
        @DisplayName("필터: 행위자·행위·사업, 사업 이름만 보여 준다")
        void filters() {
            loginAs(admin);
            var byActor = auditLogs.search(today.minusDays(1), today, pmo.getUsername(), null, null, 0, 50);
            assertThat(byActor.items()).singleElement().satisfies(r -> {
                assertThat(r.action()).isEqualTo("READ");
                assertThat(r.projectName()).isEqualTo("가상 콘솔 사업 A");
                assertThat(r.basis()).isEqualTo("PMO");
            });
            assertThat(auditLogs.search(today.minusDays(1), today, null, "ROLE_CHANGED", null, 0, 50).items())
                .extracting(AuditLogPage.AuditLogRow::actorUserId).contains(admin.getUserId());
            assertThat(auditLogs.search(today.minusDays(1), today, null, null, normal.getProjectId(), 0, 50).total())
                .isEqualTo(1);
        }

        @Test
        @DisplayName("기간 필수·역순·1년 초과는 400, 페이지 크기 상한 200")
        void validation() {
            loginAs(admin);
            assertThatThrownBy(() -> auditLogs.search(null, today, null, null, null, 0, 50))
                .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> auditLogs.search(today, today.minusDays(1), null, null, null, 0, 50))
                .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> auditLogs.search(today.minusDays(400), today, null, null, null, 0, 50))
                .isInstanceOf(IllegalArgumentException.class);
            assertThat(auditLogs.search(today, today, null, null, null, 0, 1000).size()).isEqualTo(200);
        }

        @Test
        @DisplayName("조회 자체도 AUDIT_VIEWED로 남긴다 (10분 1건)")
        void viewIsAudited() {
            loginAs(admin);
            auditLogs.search(today, today, null, null, null, 0, 50);
            auditLogs.search(today, today, null, null, null, 1, 50);
            assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM audit_log WHERE actor_user_id = ? AND action = 'AUDIT_VIEWED'", Long.class,
                admin.getUserId())).isEqualTo(1);
        }
    }
}
