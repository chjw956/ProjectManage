package com.example.projtrack.auth;

import com.example.projtrack.TestcontainersConfiguration;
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
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** PMO·SYS_ADMIN 접근과 감사 로그 (docs/plans/slice-collab-base.md §A, §C) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class AuditedAccessTest {

    @Autowired ProjectAccessChecker checker;
    @Autowired AuditLogRepository auditRepo;
    @PersistenceContext EntityManager em;

    Project normal, secret;
    AppUser pm, pmo;

    @BeforeEach
    void setUp() {
        normal = project(em, "가상 일반 사업", "INTERNAL", "NORMAL", "D100");
        secret = project(em, "가상 기밀 사업", "INTERNAL", "SECRET", "D100");
        pm = activeUser(em, "pm", "D100");
        member(em, normal, pm, "PM");
        member(em, secret, pm, "PM");
        pmo = user(em, "pmo", "D200", false, "ACTIVE", "PMO");
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private List<AuditLog> audits(Project p) {
        return auditRepo.findByProjectIdOrderByOccurredAtDesc(p.getProjectId());
    }

    @Test
    @DisplayName("PMO 상세 조회 → 감사 READ 1건 (근거 PMO), 10분 안 재조회는 추가 기록 없음")
    void pmoReadAuditedOnce() {
        loginAs(pmo);
        checker.checkRead(normal.getProjectId());
        checker.checkRead(normal.getProjectId());

        assertThat(audits(normal)).singleElement().satisfies(a -> {
            assertThat(a.getAction()).isEqualTo("READ");
            assertThat(a.getBasis()).isEqualTo("PMO");
            assertThat(a.getActorUsername()).isEqualTo(pmo.getUsername());
        });
    }

    @Test
    @DisplayName("PMO 관리 → 매번 MANAGE 기록 / 쓰기는 거부되고 DENIED 1건 (logging-review L-3)")
    void pmoManageAuditedEveryTime() {
        loginAs(pmo);
        checker.checkManage(normal.getProjectId());
        checker.checkManage(normal.getProjectId());
        assertThatThrownBy(() -> checker.checkWrite(normal.getProjectId())).isInstanceOf(AccessDeniedException.class);

        assertThat(audits(normal)).extracting(AuditLog::getAction).containsExactlyInAnyOrder("MANAGE", "MANAGE", "DENIED");
    }

    @Test
    @DisplayName("PMO는 기밀 사업 조회·관리 불가 (열람 권한 없음) → 접근 기록은 없고 거부 시도 DENIED 1건")
    void pmoSecretDenied() {
        loginAs(pmo);
        assertThatThrownBy(() -> checker.checkRead(secret.getProjectId())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> checker.checkManage(secret.getProjectId())).isInstanceOf(AccessDeniedException.class);
        assertThat(audits(secret)).extracting(AuditLog::getAction).containsExactly("DENIED");
    }

    @Test
    @DisplayName("참여자 조회·쓰기는 감사 기록 없음")
    void memberNotAudited() {
        loginAs(pm);
        checker.checkRead(normal.getProjectId());
        checker.checkWrite(normal.getProjectId());
        assertThat(audits(normal)).isEmpty();
    }

    @Test
    @DisplayName("SYS_ADMIN → 사업 조회 불가")
    void sysAdminCannotRead() {
        loginAs(user(em, "sa", "D900", false, "ACTIVE", "SYS_ADMIN"));
        assertThatThrownBy(() -> checker.checkRead(normal.getProjectId())).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("PM 판정: 활성 PM 통과, PMO는 거부")
    void activePm() {
        loginAs(pm);
        assertThatCode(() -> checker.checkActivePm(normal.getProjectId())).doesNotThrowAnyException();
        loginAs(pmo);
        assertThatThrownBy(() -> checker.checkActivePm(normal.getProjectId())).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("사용자 검색 권한: 활성 PM·PMO 통과, 일반 참여자 거부 (S1-2)")
    void searchUsersPermission() {
        AppUser plain = activeUser(em, "plain", "D300");
        member(em, normal, plain, "MEMBER");
        loginAs(pm);
        assertThatCode(() -> checker.checkCanSearchUsers()).doesNotThrowAnyException();
        loginAs(pmo);
        assertThatCode(() -> checker.checkCanSearchUsers()).doesNotThrowAnyException();
        loginAs(plain);
        assertThatThrownBy(() -> checker.checkCanSearchUsers()).isInstanceOf(AccessDeniedException.class);
    }
}
