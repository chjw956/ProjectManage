package com.example.projtrack.auth.grant;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.audit.AuditLog;
import com.example.projtrack.auth.audit.AuditLogRepository;
import com.example.projtrack.auth.domain.AppUser;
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
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 기밀 열람 권한: PMO 요청 → PM 승인 → 최대 30일 조회만 (D-3) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class AccessGrantServiceTest {

    @Autowired AccessGrantService service;
    @Autowired ProjectAccessChecker checker;
    @Autowired ProjectAccessGrantRepository grantRepo;
    @Autowired AuditLogRepository auditRepo;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    Project secret, normal;
    AppUser pm, pmo;

    @BeforeEach
    void setUp() {
        secret = project(em, "가상 기밀 사업", "INTERNAL", "SECRET", "D100");
        normal = project(em, "가상 일반 사업", "INTERNAL", "NORMAL", "D100");
        pm = activeUser(em, "pm", "D100");
        member(em, secret, pm, "PM");
        member(em, normal, pm, "PM");
        pmo = user(em, "pmo", "D200", false, "ACTIVE", "PMO");
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private AccessGrantResponse requestAsPmo(int days) {
        loginAs(pmo);
        return service.request(secret.getProjectId(), "분기 점검", days);
    }

    private long notifications(AppUser to, String type) {
        return jdbc.queryForObject("SELECT count(*) FROM notification WHERE recipient_id = ? AND type = ?",
            Long.class, to.getUserId(), type);
    }

    @Test
    @DisplayName("PMO 요청 → REQUESTED, 사업 PM에게 알림, 감사 기록. 아직 조회 불가")
    void request() {
        var g = requestAsPmo(7);

        assertThat(g.status()).isEqualTo("REQUESTED");
        assertThat(notifications(pm, "ACCESS_REQUESTED")).isEqualTo(1);
        assertThat(auditRepo.findByProjectIdOrderByOccurredAtDesc(secret.getProjectId()))
            .extracting(AuditLog::getAction).contains("ACCESS_REQUESTED");
        assertThatThrownBy(() -> checker.checkRead(secret.getProjectId())).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("요청 거부 조건: PMO 아님 403 / 일반 사업 400 / 대기 중 중복 400 / 31일 400")
    void requestValidation() {
        loginAs(pm);
        assertThatThrownBy(() -> service.request(secret.getProjectId(), "r", 7)).isInstanceOf(AccessDeniedException.class);
        loginAs(pmo);
        assertThatThrownBy(() -> service.request(normal.getProjectId(), "r", 7)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.request(secret.getProjectId(), "r", 31)).isInstanceOf(IllegalArgumentException.class);
        service.request(secret.getProjectId(), "r", 7);
        assertThatThrownBy(() -> service.request(secret.getProjectId(), "r", 7)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("PM 승인 → PMO 조회 가능(근거 GRANT, 감사), 쓰기·관리 불가, 예산 금액 가능, 요청자에게 알림")
    void approve() {
        var g = requestAsPmo(7);
        loginAs(pm);
        var approved = service.decide(secret.getProjectId(), g.grantId(), true, "점검 기간만");
        assertThat(approved.status()).isEqualTo("APPROVED");
        assertThat(approved.active()).isTrue();
        assertThat(approved.expiresAt()).isAfter(OffsetDateTime.now().plusDays(6));
        assertThat(notifications(pmo, "ACCESS_DECIDED")).isEqualTo(1);

        loginAs(pmo);
        assertThatCode(() -> checker.checkRead(secret.getProjectId())).doesNotThrowAnyException();
        assertThatThrownBy(() -> checker.checkWrite(secret.getProjectId())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> checker.checkManage(secret.getProjectId())).isInstanceOf(AccessDeniedException.class);
        assertThat(checker.canViewBudgetAmount(secret.getProjectId())).isTrue();
        assertThat(auditRepo.findByProjectIdOrderByOccurredAtDesc(secret.getProjectId()))
            .anySatisfy(a -> {
                assertThat(a.getAction()).isEqualTo("READ");
                assertThat(a.getBasis()).isEqualTo("GRANT");
            });
    }

    @Test
    @DisplayName("승인·거절은 사업의 활성 PM만 (PMO 본인 승인 불가)")
    void onlyPmDecides() {
        var g = requestAsPmo(7);
        assertThatThrownBy(() -> service.decide(secret.getProjectId(), g.grantId(), true, null))
            .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("거절 → 계속 조회 불가, 다시 요청 가능")
    void reject() {
        var g = requestAsPmo(7);
        loginAs(pm);
        assertThat(service.decide(secret.getProjectId(), g.grantId(), false, "필요 없음").status()).isEqualTo("REJECTED");
        loginAs(pmo);
        assertThatThrownBy(() -> checker.checkRead(secret.getProjectId())).isInstanceOf(AccessDeniedException.class);
        assertThatCode(() -> service.request(secret.getProjectId(), "다시", 3)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("만료되면 조회 불가")
    void expired() {
        var g = requestAsPmo(7);
        loginAs(pm);
        service.decide(secret.getProjectId(), g.grantId(), true, null);
        var entity = grantRepo.findById(g.grantId()).orElseThrow();
        entity.setExpiresAt(OffsetDateTime.now().minusMinutes(1));
        em.flush();

        loginAs(pmo);
        assertThatThrownBy(() -> checker.checkRead(secret.getProjectId())).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("PM 회수 → 즉시 조회 불가, 감사 ACCESS_REVOKED")
    void revoke() {
        var g = requestAsPmo(7);
        loginAs(pm);
        service.decide(secret.getProjectId(), g.grantId(), true, null);
        var revoked = service.revoke(secret.getProjectId(), g.grantId(), "점검 종료");
        assertThat(revoked.status()).isEqualTo("REVOKED");

        loginAs(pmo);
        assertThatThrownBy(() -> checker.checkRead(secret.getProjectId())).isInstanceOf(AccessDeniedException.class);
        assertThat(auditRepo.findByProjectIdOrderByOccurredAtDesc(secret.getProjectId()))
            .extracting(AuditLog::getAction).contains("ACCESS_REVOKED");
    }

    @Test
    @DisplayName("내역: PM은 전체, PMO는 본인 요청, 그 외 403")
    void list() {
        requestAsPmo(7);
        loginAs(pm);
        assertThat(service.list(secret.getProjectId())).hasSize(1);
        loginAs(pmo);
        assertThat(service.list(secret.getProjectId())).hasSize(1);
        loginAs(activeUser(em, "other", "D300"));
        assertThatThrownBy(() -> service.list(secret.getProjectId())).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("내가 보낸 요청 전체(mine): PMO만, 사업명과 함께 최신순 (관리자 콘솔)")
    void mine() {
        loginAs(pmo);
        service.request(secret.getProjectId(), "분기 점검", 7);
        var mine = service.mine();
        assertThat(mine).singleElement().satisfies(m -> {
            assertThat(m.projectName()).isEqualTo("가상 기밀 사업");
            assertThat(m.grant().status()).isEqualTo("REQUESTED");
        });
        loginAs(pm);
        assertThatThrownBy(() -> service.mine()).isInstanceOf(AccessDeniedException.class);
    }
}
