package com.example.projtrack.auth;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.policy.ProjectScope;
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

import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** ProjectAccessChecker + DB (project_member, app_user, app_user_role) 통합 확인. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class ProjectAccessCheckerTest {

    @Autowired ProjectAccessChecker checker;
    @PersistenceContext EntityManager em;

    Project normal;
    Project secret;
    AppUser pm;

    @BeforeEach
    void setUp() {
        normal = project(em, "가상 일반 사업", "INTERNAL", "NORMAL", "D100");
        secret = project(em, "가상 기밀 사업", "INTERNAL", "SECRET", "D100");
        pm = activeUser(em, "pm", "D100");
        member(em, normal, pm, "PM");
        member(em, secret, pm, "PM");
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    @Test
    @DisplayName("PM → 조회·쓰기·관리·금액 모두 통과")
    void pmPasses() {
        loginAs(pm);
        assertThatCode(() -> {
            checker.checkRead(normal.getProjectId());
            checker.checkWrite(normal.getProjectId());
            checker.checkManage(normal.getProjectId());
        }).doesNotThrowAnyException();
        assertThat(checker.canViewBudgetAmount(normal.getProjectId())).isTrue();
    }

    @Test
    @DisplayName("비참여자 조회 → AccessDeniedException")
    void nonMemberDenied() {
        loginAs(activeUser(em, "outsider", "D200"));
        assertThatThrownBy(() -> checker.checkRead(normal.getProjectId()))
            .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("미인증 요청 → AccessDeniedException")
    void anonymousDenied() {
        logout();
        assertThatThrownBy(() -> checker.checkRead(normal.getProjectId()))
            .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("app_user에 없는 계정 → AccessDeniedException")
    void unknownAccountDenied() {
        loginAs("no-such-user");
        assertThatThrownBy(() -> checker.checkRead(normal.getProjectId()))
            .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("존재하지 않는 사업 → NoSuchElementException(404)")
    void unknownProject() {
        loginAs(pm);
        assertThatThrownBy(() -> checker.checkRead(-1L)).isInstanceOf(NoSuchElementException.class);
    }

    @Test
    @DisplayName("퇴사 처리 전(left_at 비어 있음)이라도 재직상태 RETIRED면 거부")
    void retiredMemberDenied() {
        AppUser retired = user(em, "retired", "D100", false, "RETIRED");
        member(em, normal, retired, "MEMBER");
        loginAs(retired);
        assertThatThrownBy(() -> checker.checkRead(normal.getProjectId()))
            .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("left_at이 지난 참여자 → 거부")
    void leftMemberDenied() {
        AppUser left = activeUser(em, "left", "D300");
        member(em, normal, left, "MEMBER", LocalDate.of(2020, 1, 1));
        loginAs(left);
        assertThatThrownBy(() -> checker.checkRead(normal.getProjectId()))
            .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("투입일이 미래인 참여자 → 아직 거부 (기밀 사업 포함)")
    void futureMemberDenied() {
        AppUser future = activeUser(em, "future", "D300");
        var m = member(em, secret, future, "PM");
        m.setJoinedAt(LocalDate.now().plusYears(1));
        em.flush();
        loginAs(future);
        assertThatThrownBy(() -> checker.checkRead(secret.getProjectId()))
            .isInstanceOf(AccessDeniedException.class);
        assertThat(checker.scopeOf(List.of(secret)))
            .containsEntry(secret.getProjectId(), ProjectScope.NONE);
    }

    @Test
    @DisplayName("APPROVER → 조회는 되지만 쓰기는 거부")
    void approverReadOnly() {
        AppUser approver = activeUser(em, "approver", "D300");
        member(em, normal, approver, "APPROVER");
        loginAs(approver);
        assertThatCode(() -> checker.checkRead(normal.getProjectId())).doesNotThrowAnyException();
        assertThatThrownBy(() -> checker.checkWrite(normal.getProjectId()))
            .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("소관 팀장: 일반 사업은 조회만, 기밀 사업은 조회 거부")
    void deptHead() {
        loginAs(user(em, "head", "D100", true, "ACTIVE"));
        assertThatCode(() -> checker.checkRead(normal.getProjectId())).doesNotThrowAnyException();
        assertThatThrownBy(() -> checker.checkWrite(normal.getProjectId()))
            .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> checker.checkRead(secret.getProjectId()))
            .isInstanceOf(AccessDeniedException.class);
        assertThat(checker.canViewBudgetAmount(normal.getProjectId())).isFalse();
    }

    @Test
    @DisplayName("scopeOf: 사용자별 일괄 판정 (참여 FULL / 팀장 FULL_READ·MASKED / 무관 NONE)")
    void scopeOf() {
        Project other = project(em, "가상 타부서 사업", "INTERNAL", "NORMAL", "D900");

        loginAs(pm);
        assertThat(checker.scopeOf(List.of(normal, secret, other)))
            .containsEntry(normal.getProjectId(), ProjectScope.FULL)
            .containsEntry(secret.getProjectId(), ProjectScope.FULL)
            .containsEntry(other.getProjectId(), ProjectScope.NONE);

        loginAs(user(em, "head2", "D100", true, "ACTIVE"));
        assertThat(checker.scopeOf(List.of(normal, secret, other)))
            .containsEntry(normal.getProjectId(), ProjectScope.FULL_READ)
            .containsEntry(secret.getProjectId(), ProjectScope.MASKED)
            .containsEntry(other.getProjectId(), ProjectScope.NONE);

        loginAs(user(em, "pmo", "D500", false, "ACTIVE", "PMO"));
        assertThat(checker.scopeOf(List.of(normal, secret, other)))
            .containsEntry(normal.getProjectId(), ProjectScope.FULL_READ)
            .containsEntry(secret.getProjectId(), ProjectScope.MASKED)
            .containsEntry(other.getProjectId(), ProjectScope.FULL_READ);

        loginAs(user(em, "sysadmin", "D900", false, "ACTIVE", "SYS_ADMIN"));
        assertThat(checker.scopeOf(List.of(normal, secret, other)))
            .containsEntry(normal.getProjectId(), ProjectScope.NONE)
            .containsEntry(secret.getProjectId(), ProjectScope.NONE)
            .containsEntry(other.getProjectId(), ProjectScope.NONE);
    }

    @Test
    @DisplayName("FINANCE 참여자(MEMBER) → 금액 조회 가능 / 일반 MEMBER → 불가")
    void financeBudget() {
        AppUser fin = user(em, "fin", "D400", false, "ACTIVE", "FINANCE");
        AppUser plain = activeUser(em, "plain", "D300");
        member(em, normal, fin, "MEMBER");
        member(em, normal, plain, "MEMBER");

        loginAs(fin);
        assertThat(checker.canViewBudgetAmount(normal.getProjectId())).isTrue();
        loginAs(plain);
        assertThat(checker.canViewBudgetAmount(normal.getProjectId())).isFalse();
    }

    @Test
    @DisplayName("checkAdmin: SYS_ADMIN만 통과 (PMO 불가)")
    void checkAdmin() {
        loginAs(pm);
        assertThatThrownBy(() -> checker.checkAdmin()).isInstanceOf(AccessDeniedException.class);
        loginAs(user(em, "pmo2", "D500", false, "ACTIVE", "PMO"));
        assertThatThrownBy(() -> checker.checkAdmin()).isInstanceOf(AccessDeniedException.class);
        loginAs(user(em, "admin2", "D500", false, "ACTIVE", "SYS_ADMIN"));
        assertThatCode(() -> checker.checkAdmin()).doesNotThrowAnyException();
    }
}
