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
        @DisplayName("퇴사한 PMO → NONE")
        void retiredPmo() {
            var p = project("NORMAL", "INTERNAL", "D100");
            assertThat(AccessPolicy.scope(user("RETIRED", "D100", false, "PMO"), p)).isEqualTo(NONE);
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
        @DisplayName("겸직: 대표 소속이 아니어도 자회사 소속이 주관 부서 팀장이면 FULL_READ (V21)")
        void deptHeadOfSubsidiaryAffiliation() {
            // 대표 소속(본사 D200)은 팀장이 아니고, 자회사 소속 S100의 팀장
            var dual = new UserContext(10L, "tester", "ACTIVE", "D200", false, Set.of(), Set.of("S100"));
            assertThat(AccessPolicy.scope(dual, project("NORMAL", "INTERNAL", "S100"))).isEqualTo(FULL_READ);
            assertThat(AccessPolicy.scope(dual, project("NORMAL", "INTERNAL", "D200"))).isEqualTo(NONE);
            assertThat(AccessPolicy.scope(dual, project("SECRET", "INTERNAL", "S100"))).isEqualTo(MASKED);
        }

        @Test
        @DisplayName("주관 부서 없는 사업 → 팀장 조회 대상 아님")
        void noOwnerDept() {
            assertThat(AccessPolicy.scope(user("ACTIVE", "D100", true), project("NORMAL", "INTERNAL", null)))
                .isEqualTo(NONE);
        }

        @Test
        @DisplayName("PMO → 사내·정부 사업 모두 FULL_READ, 쓰기 불가 (D-2, D-4)")
        void pmo() {
            var pmo = user("ACTIVE", "D300", false, "PMO");
            for (String type : new String[]{"INTERNAL", "GOV"}) {
                var p = project("NORMAL", type, "D100");
                assertThat(AccessPolicy.scope(pmo, p)).isEqualTo(FULL_READ);
                assertThat(AccessPolicy.canWrite(pmo, p)).isFalse();
            }
        }

        @Test
        @DisplayName("SYS_ADMIN → 사업 내용 없음 (NONE)")
        void sysAdmin() {
            var sa = user("ACTIVE", "D900", false, "SYS_ADMIN");
            assertThat(AccessPolicy.scope(sa, project("NORMAL", "INTERNAL", "D100"))).isEqualTo(NONE);
            assertThat(AccessPolicy.scope(sa, project("NORMAL", "GOV", "D100"))).isEqualTo(NONE);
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
        @DisplayName("PMO(비참여, 열람 권한 없음) → MASKED")
        void pmo() {
            assertThat(AccessPolicy.scope(user("ACTIVE", "D300", false, "PMO"), project("SECRET", "GOV", "D100")))
                .isEqualTo(MASKED);
        }

        @Test
        @DisplayName("SYS_ADMIN → NONE (목록에도 안 나옴)")
        void sysAdmin() {
            assertThat(AccessPolicy.scope(user("ACTIVE", "D900", false, "SYS_ADMIN"), project("SECRET", "INTERNAL", "D100")))
                .isEqualTo(NONE);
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
        @DisplayName("PMO → 사내·정부 사업 모두 가능 (D-7)")
        void pmo() {
            var pmo = user("ACTIVE", "D300", false, "PMO");
            assertThat(AccessPolicy.canViewBudgetAmount(pmo, project("NORMAL", "GOV", "D100"))).isTrue();
            assertThat(AccessPolicy.canViewBudgetAmount(pmo, project("NORMAL", "INTERNAL", "D100"))).isTrue();
        }

        @Test
        @DisplayName("PMO + 기밀: 열람 권한이 없으면 불가, 있으면 가능")
        void pmoSecret() {
            var pmo = user("ACTIVE", "D300", false, "PMO");
            assertThat(AccessPolicy.canViewBudgetAmount(pmo, project("SECRET", "GOV", "D100"))).isFalse();
            assertThat(AccessPolicy.canViewBudgetAmount(pmo, granted(project("SECRET", "GOV", "D100")))).isTrue();
        }

        @Test
        @DisplayName("SYS_ADMIN → 불가")
        void sysAdmin() {
            assertThat(AccessPolicy.canViewBudgetAmount(user("ACTIVE", "D900", false, "SYS_ADMIN", "FINANCE"),
                project("NORMAL", "INTERNAL", "D100"))).isFalse();
        }

        @Test
        @DisplayName("팀장(FULL_READ) → 불가")
        void deptHead() {
            assertThat(AccessPolicy.canViewBudgetAmount(user("ACTIVE", "D100", true), project("NORMAL", "INTERNAL", "D100")))
                .isFalse();
        }

        @Test
        @DisplayName("기밀 사업 MASKED 대상 FINANCE 겸 PMO(권한 없음) → 불가")
        void maskedFinance() {
            var u = user("ACTIVE", "D400", false, "FINANCE", "PMO");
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
    @Nested
    @DisplayName("기밀 열람 권한 (D-3)")
    class Grant {

        @Test
        @DisplayName("PMO + 유효한 열람 권한 → FULL_READ, 근거 GRANT, 쓰기·관리 불가")
        void pmoWithGrant() {
            var pmo = user("ACTIVE", "D300", false, "PMO");
            var p = granted(project("SECRET", "INTERNAL", "D100"));
            var d = AccessPolicy.decide(pmo, p);
            assertThat(d.scope()).isEqualTo(FULL_READ);
            assertThat(d.basis()).isEqualTo(AccessBasis.GRANT);
            assertThat(AccessPolicy.canWrite(pmo, p)).isFalse();
            assertThat(AccessPolicy.canManage(pmo, p)).isFalse();
        }

        @Test
        @DisplayName("PMO가 아닌 사람은 권한 행이 있어도 열람 불가 (역할 해제 후 남은 권한)")
        void grantRequiresPmo() {
            var head = user("ACTIVE", "D100", true);
            assertThat(AccessPolicy.scope(head, granted(project("SECRET", "INTERNAL", "D100")))).isEqualTo(MASKED);
            assertThat(AccessPolicy.scope(user(), granted(project("SECRET", "INTERNAL", "D100")))).isEqualTo(NONE);
        }

        @Test
        @DisplayName("일반 사업에는 열람 권한이 영향 없음 (PMO는 원래 FULL_READ, 근거 PMO)")
        void grantIrrelevantForNormal() {
            var d = AccessPolicy.decide(user("ACTIVE", "D300", false, "PMO"), granted(project("NORMAL", "INTERNAL", "D100")));
            assertThat(d.scope()).isEqualTo(FULL_READ);
            assertThat(d.basis()).isEqualTo(AccessBasis.PMO);
        }
    }

    // =========================================================================
    @Nested
    @DisplayName("관리 권한·결정 확정")
    class Manage {

        @Test
        @DisplayName("PMO → 일반 사업 관리 가능, 기밀 사업 관리 불가")
        void pmoManage() {
            var pmo = user("ACTIVE", "D300", false, "PMO");
            assertThat(AccessPolicy.canManage(pmo, project("NORMAL", "INTERNAL", "D100"))).isTrue();
            assertThat(AccessPolicy.canManage(pmo, project("SECRET", "INTERNAL", "D100"))).isFalse();
        }

        @Test
        @DisplayName("PMO가 소관 팀장이기도 해도 관리 가능 (근거는 DEPT_HEAD)")
        void pmoAlsoDeptHead() {
            var u = user("ACTIVE", "D100", true, "PMO");
            var p = project("NORMAL", "INTERNAL", "D100");
            assertThat(AccessPolicy.canManage(u, p)).isTrue();
            assertThat(AccessPolicy.decide(u, p).basis()).isEqualTo(AccessBasis.DEPT_HEAD);
        }

        @Test
        @DisplayName("결정 확정은 활성 PM만 (PMO·MEMBER 불가)")
        void confirmDecision() {
            assertThat(AccessPolicy.canConfirmDecision(user(), project("NORMAL", "INTERNAL", "D100", "PM"))).isTrue();
            assertThat(AccessPolicy.canConfirmDecision(user(), project("NORMAL", "INTERNAL", "D100", "MEMBER"))).isFalse();
            assertThat(AccessPolicy.canConfirmDecision(user("ACTIVE", "D300", false, "PMO"),
                project("NORMAL", "INTERNAL", "D100"))).isFalse();
        }

        @Test
        @DisplayName("팀장·SYS_ADMIN → 관리 불가")
        void othersCannotManage() {
            assertThat(AccessPolicy.canManage(user("ACTIVE", "D100", true), project("NORMAL", "INTERNAL", "D100"))).isFalse();
            assertThat(AccessPolicy.canManage(user("ACTIVE", "D900", false, "SYS_ADMIN"), project("NORMAL", "INTERNAL", "D100"))).isFalse();
        }
    }

    // =========================================================================
    @Nested
    @DisplayName("접근 근거 (감사 대상 판정)")
    class Basis {

        @Test
        @DisplayName("참여자 MEMBER / 팀장 DEPT_HEAD / PMO PMO / 없음 NONE")
        void bases() {
            assertThat(AccessPolicy.decide(user(), project("NORMAL", "INTERNAL", "D100", "MEMBER")).basis())
                .isEqualTo(AccessBasis.MEMBER);
            assertThat(AccessPolicy.decide(user("ACTIVE", "D100", true), project("NORMAL", "INTERNAL", "D100")).basis())
                .isEqualTo(AccessBasis.DEPT_HEAD);
            assertThat(AccessPolicy.decide(user("ACTIVE", "D300", false, "PMO"), project("NORMAL", "INTERNAL", "D100")).basis())
                .isEqualTo(AccessBasis.PMO);
            assertThat(AccessPolicy.decide(user(), project("NORMAL", "INTERNAL", "D100")).basis())
                .isEqualTo(AccessBasis.NONE);
        }

        @Test
        @DisplayName("감사 대상 근거는 PMO·GRANT뿐")
        void audited() {
            assertThat(AccessBasis.PMO.audited()).isTrue();
            assertThat(AccessBasis.GRANT.audited()).isTrue();
            assertThat(AccessBasis.MEMBER.audited()).isFalse();
            assertThat(AccessBasis.DEPT_HEAD.audited()).isFalse();
        }
    }

    @Nested
    @DisplayName("보관(종료) 사업 — 읽기 전용 (slice-admin.md A-2)")
    class Archived {

        @Test
        @DisplayName("PM·참여자·PMO 모두 쓰기·관리·결정 확정 거부, 조회·예산 금액은 그대로")
        void readOnly() {
            ProjectAccessInfo pm = archived(project("NORMAL", "GOV", "D100", "PM"));
            ProjectAccessInfo member = archived(project("NORMAL", "GOV", "D100", "MEMBER"));
            UserContext pmo = user("ACTIVE", "D900", false, "PMO");

            assertThat(AccessPolicy.canRead(user(), pm)).isTrue();
            assertThat(AccessPolicy.canWrite(user(), pm)).isFalse();
            assertThat(AccessPolicy.canWrite(user(), member)).isFalse();
            assertThat(AccessPolicy.canManage(user(), pm)).isFalse();
            assertThat(AccessPolicy.canConfirmDecision(user(), pm)).isFalse();
            assertThat(AccessPolicy.canManage(pmo, archived(project("NORMAL", "GOV", "D100")))).isFalse();
            assertThat(AccessPolicy.canViewBudgetAmount(user(), pm)).isTrue();
        }

        @Test
        @DisplayName("보관은 관리 권한(PM, 기밀 아닌 사업의 PMO), 해제는 PMO만 (기밀 포함, 이름·상태만 보는 사업도)")
        void archiveAndRestore() {
            UserContext pmo = user("ACTIVE", "D900", false, "PMO");
            assertThat(AccessPolicy.canArchive(user(), project("NORMAL", "GOV", "D100", "PM"))).isTrue();
            assertThat(AccessPolicy.canArchive(pmo, project("NORMAL", "GOV", "D100"))).isTrue();
            assertThat(AccessPolicy.canArchive(pmo, project("SECRET", "GOV", "D100"))).isFalse();
            assertThat(AccessPolicy.canArchive(user(), project("NORMAL", "GOV", "D100", "MEMBER"))).isFalse();

            assertThat(AccessPolicy.canUnarchive(pmo, archived(project("SECRET", "GOV", "D100")))).isTrue();
            assertThat(AccessPolicy.canUnarchive(user(), archived(project("NORMAL", "GOV", "D100", "PM")))).isFalse();
            assertThat(AccessPolicy.canUnarchive(pmo, project("NORMAL", "GOV", "D100"))).isFalse();
            assertThat(AccessPolicy.canUnarchive(user("LEAVE", "D900", false, "PMO"),
                archived(project("NORMAL", "GOV", "D100")))).isFalse();
        }
    }

    // =========================================================================

    private static ProjectAccessInfo granted(ProjectAccessInfo p) {
        return new ProjectAccessInfo(p.projectId(), p.type(), p.securityLevel(), p.ownerDeptCode(), p.activeRoles(), true);
    }

    private static UserContext user() {
        return user("ACTIVE", "D200", false);
    }

    private static UserContext user(String status, String dept, boolean head, String... roles) {
        return new UserContext(10L, "tester", status, dept, head, Set.of(roles));
    }

    private static ProjectAccessInfo project(String level, String type, String ownerDept, String... activeRoles) {
        return new ProjectAccessInfo(1L, type, level, ownerDept, Set.of(activeRoles));
    }

    private static ProjectAccessInfo archived(ProjectAccessInfo p) {
        return new ProjectAccessInfo(p.projectId(), p.type(), p.securityLevel(), p.ownerDeptCode(), p.activeRoles(),
            p.grantActive(), true);
    }
}
