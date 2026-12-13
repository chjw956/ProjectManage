package com.example.projtrack.auth;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.ehr.EhrSyncAdminService;
import com.example.projtrack.project.domain.Project;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 권한 거부 감사(DENIED)·감사 로그 수정 차단·e-HR 수동 실행 기록 (logging-review.md L-B·L-D, 결정 L-3·L-5) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class AuditDeniedTest {

    @Autowired ProjectAccessChecker checker;
    @Autowired EhrSyncAdminService ehrAdmin;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager txManager;
    @PersistenceContext EntityManager em;

    AppUser pm;
    AppUser outsider;
    Project project;

    @BeforeEach
    void setUp() {
        pm = activeUser(em, "dpm", "D790");
        outsider = activeUser(em, "dout", "D791");
        project = project(em, "가상 거부 기록 사업", "INTERNAL", "NORMAL", "D790");
        member(em, project, pm, "PM");
        em.flush();
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private long denied(String username, Long projectId) {
        return projectId == null
            ? jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'DENIED' AND actor_username = ? AND project_id IS NULL",
                Long.class, username)
            : jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'DENIED' AND actor_username = ? AND project_id = ?",
                Long.class, username, projectId);
    }

    @Test
    @DisplayName("비참여자의 사업 접근 거부는 DENIED로 남고, 10분 안의 반복은 1건")
    void projectDenied() {
        loginAs(outsider);
        Long pid = project.getProjectId();
        assertThatThrownBy(() -> checker.checkRead(pid)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> checker.checkWrite(pid)).isInstanceOf(AccessDeniedException.class);
        assertThat(denied(outsider.getUsername(), pid)).isEqualTo(1);
        String detail = jdbc.queryForObject("SELECT detail::text FROM audit_log WHERE action = 'DENIED' AND actor_username = ?",
            String.class, outsider.getUsername());
        assertThat(detail).contains("PROJECT");
    }

    @Test
    @DisplayName("보관 사업에 PM이 쓰려는 것은 읽기 전용 안내일 뿐 DENIED가 아니다")
    void archivedIsNotDenied() {
        jdbc.update("UPDATE project SET archived_at = now(), archived_reason = '종료' WHERE project_id = ?", project.getProjectId());
        em.clear();
        loginAs(pm);
        assertThatThrownBy(() -> checker.checkWrite(project.getProjectId()))
            .isInstanceOf(AccessDeniedException.class).hasMessageContaining("읽기 전용");
        assertThat(denied(pm.getUsername(), project.getProjectId())).isZero();
    }

    @Test
    @DisplayName("관리자 기능 거부·미등록 계정도 DENIED (사업 없음)")
    void globalDenied() {
        loginAs(outsider);
        assertThatThrownBy(() -> checker.checkAdmin()).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> checker.requirePmo()).isInstanceOf(AccessDeniedException.class);
        assertThat(denied(outsider.getUsername(), null)).isEqualTo(1);   // 10분 1건

        loginAs("ghost-not-registered");
        assertThatThrownBy(() -> checker.requireActiveUser()).isInstanceOf(AccessDeniedException.class);
        assertThat(denied("ghost-not-registered", null)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT actor_user_id FROM audit_log WHERE actor_username = 'ghost-not-registered'",
            Long.class)).isNull();
    }

    @Test
    @DisplayName("감사 로그는 고치거나 지울 수 없다 (트리거)")
    void appendOnly() {
        loginAs(outsider);
        assertThatThrownBy(() -> checker.checkRead(project.getProjectId())).isInstanceOf(AccessDeniedException.class);
        Long id = jdbc.queryForObject("SELECT audit_id FROM audit_log WHERE actor_username = ?", Long.class, outsider.getUsername());
        // 실패한 문장은 트랜잭션을 깨뜨리므로 문장마다 따로 연다
        var tx = new TransactionTemplate(txManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        assertThatThrownBy(() -> tx.executeWithoutResult(st -> jdbc.update("UPDATE audit_log SET action = 'READ' WHERE audit_id = ?", id)))
            .hasStackTraceContaining("감사 로그는 고치거나 지울 수 없습니다");
        assertThatThrownBy(() -> tx.executeWithoutResult(st -> jdbc.update("DELETE FROM audit_log WHERE audit_id = ?", id)))
            .hasStackTraceContaining("감사 로그는 고치거나 지울 수 없습니다");
        assertThat(jdbc.queryForObject("SELECT action FROM audit_log WHERE audit_id = ?", String.class, id)).isEqualTo("DENIED");
    }

    @Test
    @DisplayName("관리자가 직접 돌린 e-HR 동기화는 EHR_SYNC_RUN으로 남는다")
    void ehrManualRun() {
        AppUser admin = user(em, "dadm", "D792", false, "ACTIVE", "SYS_ADMIN");
        em.flush();
        loginAs(admin);
        var result = ehrAdmin.runNow(true);
        String detail = jdbc.queryForObject("SELECT detail::text FROM audit_log WHERE action = 'EHR_SYNC_RUN' AND actor_user_id = ?",
            String.class, admin.getUserId());
        assertThat(detail).contains("\"dryRun\": true").contains("\"runId\": " + result.runId());
    }
}
