package com.example.projtrack.auth.policy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static com.example.projtrack.auth.policy.ProjectScope.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 사업 단위 권한 판정 (설계: docs/plans/slice-auth-ehr.md §2).
 */
class AccessPolicyTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 25);

    // =========================================================================
    @Nested
    @DisplayName("활성 참여 판정 (left_at 경계)")
    class ActiveRoles {

        @Test
        @DisplayName("left_at = null → 참여 중")
        void noLeftAt() {
            var roles = AccessPolicy.activeRoles(List.of(new MemberPeriod("PM", null)), TODAY);
            assertThat(roles).containsExactly("PM");
        }

        @Test
        @DisplayName("left_at = 오늘 → 참여 아님")
        void leftToday() {
            var roles = AccessPolicy.activeRoles(List.of(new MemberPeriod("PM", TODAY)), TODAY);
            assertThat(roles).isEmpty();
        }

        @Test
        @DisplayName("left_at = 내일 → 참여 중")
        void leftTomorrow() {
            var roles = AccessPolicy.activeRoles(List.of(new MemberPeriod("MEMBER", TODAY.plusDays(1))), TODAY);
            assertThat(roles).containsExactly("MEMBER");
        }

        @Test
        @DisplayName("투입일 = 내일 → 아직 참여 아님 / 투입일 = 오늘 → 참여 중")
        void joinedAtBoundary() {
            assertThat(AccessPolicy.activeRoles(List.of(new MemberPeriod("PM", TODAY.plusDays(1), null)), TODAY))
                .isEmpty();
            assertThat(AccessPolicy.activeRoles(List.of(new MemberPeriod("PM", TODAY, null)), TODAY))
                .containsExactly("PM");
        }

        @Test
        @DisplayName("종료된 참여 + 새 참여 → 새 역할만")
        void rejoined() {
            var roles = AccessPolicy.activeRoles(List.of(
                new MemberPeriod("PM", TODAY.minusDays(30)),
                new MemberPeriod("MEMBER", null)), TODAY);
            assertThat(roles).containsExactly("MEMBER");
        }
    }

    // =========================================================================
    @Nested
    @DisplayName("참여 역할별 권한")
    class MemberRoles {

        @Test
        @DisplayName("활성 PM → FULL, 쓰기·관리 가능")
        void pm() {
            var p = project("NORMAL", "INTERNAL", "D100", "PM");
            assertThat(AccessPolicy.scope(user(), p)).isEqualTo(FULL);
            assertThat(AccessPolicy.canRead(user(), p)).isTrue();
            assertThat(AccessPolicy.canWrite(user(), p)).isTrue();
            assertThat(AccessPolicy.canManage(user(), p)).isTrue();
        }

        @Test
        @DisplayName("MEMBER → 쓰기 가능, 관리 불가")
        void member() {
            var p = project("NORMAL", "INTERNAL", "D100", "MEMBER");
            assertThat(AccessPolicy.canWrite(user(), p)).isTrue();
            assertThat(AccessPolicy.canManage(user(), p)).isFalse();
        }

        @Test
        @DisplayName("APPROVER → 조회만")
        void approver() {
            var p = project("NORMAL", "INTERNAL", "D100", "APPROVER");
            assertThat(AccessPolicy.canRead(user(), p)).isTrue();
            assertThat(AccessPolicy.canWrite(user(), p)).isFalse();
        }

        @Test
        @DisplayName("EXTERNAL → 조회만 (D2)")
        void external() {
            var p = project("NORMAL", "INTERNAL", "D100", "EXTERNAL");
            assertThat(AccessPolicy.canRead(user(), p)).isTrue();
            assertThat(AccessPolicy.canWrite(user(), p)).isFalse();
        }
    }

    // =========================================================================
    @Nested
    @DisplayName("비참여자·재직상태")
    class NonMembers {

        @Test
        @DisplayName("비참여자 + 일반 사업 → NONE")
        void nonMember() {
            var p = project("NORMAL", "INTERNAL", "D100");
            assertThat(AccessPolicy.scope(user(), p)).isEqualTo(NONE);
            assertThat(AccessPolicy.canRead(user(), p)).isFalse();
        }

        @Test
        @DisplayName("미등록 사용자(null) → NONE")
        void unknownUser() {
            assertThat(AccessPolicy.scope(null, project("NORMAL", "INTERNAL", "D100", "PM"))).isEqualTo(NONE);
        }

        @Test
        @DisplayName("휴직 중인 PM → NONE (left_at이 비어 있어도 거부)")
        void pmOnLeave() {
            var p = project("NORMAL", "INTERNAL", "D100", "PM");
            assertThat(AccessPolicy.scope(user("LEAVE", "D100", false), p)).isEqualTo(NONE);
            assertThat(AccessPolicy.canWrite(user("LEAVE", "D100", false), p)).isFalse();
        }

        @Test
        @DisplayName("퇴사한 ADMIN → NONE")
        void retiredAdmin() {
            var p = project("NORMAL", "INTERNAL", "D100");
            assertThat(AccessPolicy.scope(user("RETIRED", "D100", false, "ADMIN"), p)).isEqualTo(NONE);
        }
    }

    // =========================================================================
    @Nested
    @DisplayName("팀장·전역 역할")
    class Scoped {

        @Test
        @DisplayName("팀장 + 주관 부서 일치 → FULL_READ, 쓰기 거부")
        void deptHeadSameDept() {
            var p = project("NORMAL", "INTERNAL", "D100");
            var head = user("ACTIVE", "D100", true);
            assertThat(AccessPolicy.scope(head, p)).isEqualTo(FULL_READ);
            assertThat(AccessPolicy.canRead(head, p)).isTrue();
            assertThat(AccessPolicy.canWrite(head, p)).isFalse();
        }

        @Test
        @DisplayName("팀장 + 주관 부서 불일치 → NONE")
        void deptHeadOtherDept() {
            assertThat(AccessPolicy.scope(user("ACTIVE", "D200", true), project("NORMAL", "INTERNAL", "D100")))
                .isEqualTo(NONE);
        }

        @Test
        @DisplayName("팀장 아님 + 같은 부서 → NONE")
        void sameDeptNotHead() {
            assertThat(AccessPolicy.scope(user("ACTIVE", "D100", false), project("NORMAL", "INTERNAL", "D100")))
                .isEqualTo(NONE);
        }

        @Test
        @DisplayName("주관 부서 없는 사업 → 팀장 조회 대상 아님")
        void noOwnerDept() {
            assertThat(AccessPolicy.scope(user("ACTIVE", "D100", true), project("NORMAL", "INTERNAL", null)))
                .isEqualTo(NONE);
        }

        @Test
        @DisplayName("GOV_MANAGER + 정부사업 → FULL_READ / 사내사업 → NONE")
        void govManager() {
            var gm = user("ACTIVE", "D300", false, "GOV_MANAGER");
            assertThat(AccessPolicy.scope(gm, project("NORMAL", "GOV", "D100"))).isEqualTo(FULL_READ);
            assertThat(AccessPolicy.scope(gm, project("NORMAL", "INTERNAL", "D100"))).isEqualTo(NONE);
        }

        @Test
        @DisplayName("ADMIN → 일반 사업 FULL_READ, 쓰기 불가")
        void admin() {
            var admin = user("ACTIVE", "D900", false, "ADMIN");
            var p = project("NORMAL", "INTERNAL", "D100");
            assertThat(AccessPolicy.scope(admin, p)).isEqualTo(FULL_READ);
            assertThat(AccessPolicy.canWrite(admin, p)).isFalse();
        }

        @Test
        @DisplayName("팀장이 참여자이기도 하면 참여 권한(FULL)이 우선")
        void headAlsoMember() {
            var p = project("NORMAL", "INTERNAL", "D100", "MEMBER");
            assertThat(AccessPolicy.scope(user("ACTIVE", "D100", true), p)).isEqualTo(FULL);
        }
    }

    // =========================================================================
    @Nested
    @DisplayName("기밀 사업 마스킹 (D1, D9)")
    class Secret {

        @Test
        @DisplayName("참여자 → FULL")
        void member() {
            assertThat(AccessPolicy.scope(user(), project("SECRET", "INTERNAL", "D100", "MEMBER"))).isEqualTo(FULL);
        }

        @Test
        @DisplayName("소관 팀장(비참여) → MASKED, 조회 불가")
        void deptHead() {
            var p = project("SECRET", "INTERNAL", "D100");
            var head = user("ACTIVE", "D100", true);
            assertThat(AccessPolicy.scope(head, p)).isEqualTo(MASKED);
            assertThat(AccessPolicy.canRead(head, p)).isFalse();
        }

        @Test
        @DisplayName("ADMIN(비참여) → MASKED")
        void admin() {
            assertThat(AccessPolicy.scope(user("ACTIVE", "D900", false, "ADMIN"), project("SECRET", "INTERNAL", "D100")))
                .isEqualTo(MASKED);
        }

        @Test
        @DisplayName("GOV_MANAGER + 기밀 정부사업 → MASKED")
        void govManager() {
            assertThat(AccessPolicy.scope(user("ACTIVE", "D300", false, "GOV_MANAGER"), project("SECRET", "GOV", "D100")))
                .isEqualTo(MASKED);
        }

        @Test
        @DisplayName("무관한 사용자 → NONE (목록에도 안 나옴)")
        void unrelated() {
            assertThat(AccessPolicy.scope(user("ACTIVE", "D200", false), project("SECRET", "INTERNAL", "D100")))
                .isEqualTo(NONE);
        }

        @Test
        @DisplayName("다른 부서 팀장 → NONE")
        void otherDeptHead() {
            assertThat(AccessPolicy.scope(user("ACTIVE", "D200", true), project("SECRET", "INTERNAL", "D100")))
                .isEqualTo(NONE);
        }
    }

    // =========================================================================
    @Nested
    @DisplayName("대외비 = 일반과 같은 규칙 (D7)")
    class Confidential {

        @Test
        @DisplayName("팀장 FULL_READ / 비참여자 NONE / 참여자 FULL")
        void sameAsNormal() {
            assertThat(AccessPolicy.scope(user("ACTIVE", "D100", true), project("CONFIDENTIAL", "INTERNAL", "D100")))
                .isEqualTo(FULL_READ);
            assertThat(AccessPolicy.scope(user(), project("CONFIDENTIAL", "INTERNAL", "D100"))).isEqualTo(NONE);
            assertThat(AccessPolicy.scope(user(), project("CONFIDENTIAL", "INTERNAL", "D100", "MEMBER"))).isEqualTo(FULL);
        }
    }

    // =========================================================================
    @Nested
    @DisplayName("예산 금액 조회")
    class BudgetAmount {

        @Test
        @DisplayName("PM → 가능")
        void pm() {
            assertThat(AccessPolicy.canViewBudgetAmount(user(), project("NORMAL", "INTERNAL", "D100", "PM"))).isTrue();
        }

        @Test
        @DisplayName("APPROVER → 가능")
        void approver() {
            assertThat(AccessPolicy.canViewBudgetAmount(user(), project("NORMAL", "INTERNAL", "D100", "APPROVER"))).isTrue();
        }

        @Test
        @DisplayName("MEMBER → 불가")
        void member() {
            assertThat(AccessPolicy.canViewBudgetAmount(user(), project("NORMAL", "INTERNAL", "D100", "MEMBER"))).isFalse();
        }

        @Test
        @DisplayName("FINANCE + 조회 범위 있음(참여자) → 가능")
        void financeWithScope() {
            var fin = user("ACTIVE", "D400", false, "FINANCE");
            assertThat(AccessPolicy.canViewBudgetAmount(fin, project("NORMAL", "INTERNAL", "D100", "MEMBER"))).isTrue();
        }

        @Test
        @DisplayName("FINANCE + 조회 범위 없음 → 불가")
        void financeWithoutScope() {
            var fin = user("ACTIVE", "D400", false, "FINANCE");
            assertThat(AccessPolicy.canViewBudgetAmount(fin, project("NORMAL", "INTERNAL", "D100"))).isFalse();
        }

        @Test
        @DisplayName("GOV_MANAGER → 정부사업만 가능")
        void govManager() {
            var gm = user("ACTIVE", "D300", false, "GOV_MANAGER");
            assertThat(AccessPolicy.canViewBudgetAmount(gm, project("NORMAL", "GOV", "D100"))).isTrue();
            assertThat(AccessPolicy.canViewBudgetAmount(gm, project("NORMAL", "INTERNAL", "D100", "MEMBER"))).isFalse();
        }

        @Test
        @DisplayName("팀장(FULL_READ) → 불가")
        void deptHead() {
            assertThat(AccessPolicy.canViewBudgetAmount(user("ACTIVE", "D100", true), project("NORMAL", "INTERNAL", "D100")))
                .isFalse();
        }

        @Test
        @DisplayName("기밀 사업 MASKED 대상 FINANCE 겸 ADMIN → 불가")
        void maskedFinance() {
            var u = user("ACTIVE", "D400", false, "FINANCE", "ADMIN");
            assertThat(AccessPolicy.canViewBudgetAmount(u, project("SECRET", "INTERNAL", "D100"))).isFalse();
        }

        @Test
        @DisplayName("휴직 중 PM → 불가")
        void pmOnLeave() {
            assertThat(AccessPolicy.canViewBudgetAmount(user("LEAVE", "D100", false), project("NORMAL", "INTERNAL", "D100", "PM")))
                .isFalse();
        }
    }

    // =========================================================================

    private static UserContext user() {
        return user("ACTIVE", "D200", false);
    }

    private static UserContext user(String status, String dept, boolean head, String... roles) {
        return new UserContext(10L, "tester", status, dept, head, Set.of(roles));
    }

    private static ProjectAccessInfo project(String level, String type, String ownerDept, String... activeRoles) {
        return new ProjectAccessInfo(1L, type, level, ownerDept, Set.of(activeRoles));
    }
}
