package com.example.projtrack.project.member;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.domain.ProjectMember;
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

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 참여자 관리 (slice-collab-base §D, S1-2~S1-4) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class ProjectMemberServiceTest {

    @Autowired ProjectMemberService service;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;

    Project p;
    AppUser pm, newbie;
    ProjectMember pmMember;

    @BeforeEach
    void setUp() {
        p = project(em, "가상 참여자 사업", "INTERNAL", "NORMAL", "D100");
        pm = activeUser(em, "pm", "D100");
        pmMember = member(em, p, pm, "PM");
        newbie = activeUser(em, "newbie", "D300");
        loginAs(pm);
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private List<Map<String, Object>> memberEvents() {
        em.flush();
        return jdbc.queryForList("SELECT summary, reason FROM timeline_event WHERE project_id = ? AND type = 'MEMBER_CHANGED'",
            p.getProjectId());
    }

    @Test
    @DisplayName("추가: 사유 없이 가능(S1-3), 타임라인·알림, 목록에 활성으로 나옴")
    void add() {
        var r = service.add(p.getProjectId(), newbie.getUserId(), "MEMBER", null, null);

        assertThat(r.active()).isTrue();
        assertThat(r.joinedAt()).isEqualTo(LocalDate.now());
        assertThat(memberEvents()).singleElement()
            .satisfies(e -> assertThat((String) e.get("summary")).contains("참여").contains("참여자"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification WHERE recipient_id = ? AND type = 'MEMBER_ADDED'",
            Long.class, newbie.getUserId())).isEqualTo(1);
        assertThat(service.list(p.getProjectId())).extracting(MemberDtos.MemberResponse::userId)
            .contains(pm.getUserId(), newbie.getUserId());
    }

    @Test
    @DisplayName("추가 거부: 비재직자, 같은 역할 중복")
    void addValidation() {
        AppUser retired = user(em, "retired", "D300", false, "RETIRED");
        assertThatThrownBy(() -> service.add(p.getProjectId(), retired.getUserId(), "MEMBER", null, null))
            .isInstanceOf(IllegalArgumentException.class);
        service.add(p.getProjectId(), newbie.getUserId(), "MEMBER", null, null);
        assertThatThrownBy(() -> service.add(p.getProjectId(), newbie.getUserId(), "MEMBER", null, null))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("역할 변경: 사유 필수, 타임라인 '역할: 참여자 → PM'")
    void changeRole() {
        var added = service.add(p.getProjectId(), newbie.getUserId(), "MEMBER", null, null);
        assertThatThrownBy(() -> service.update(p.getProjectId(), added.memberId(), "PM", null, " "))
            .isInstanceOf(IllegalArgumentException.class);

        var r = service.update(p.getProjectId(), added.memberId(), "PM", null, "공동 PM 지정");
        assertThat(r.role()).isEqualTo("PM");
        assertThat(memberEvents()).anySatisfy(e -> {
            assertThat((String) e.get("summary")).contains("역할: 참여자 → PM");
            assertThat(e.get("reason")).isEqualTo("공동 PM 지정");
        });
    }

    @Test
    @DisplayName("마지막 PM 보호(S1-4): 혼자인 PM은 역할 변경·이탈 불가, 새 PM 지정 후 가능")
    void lastPmProtected() {
        assertThatThrownBy(() -> service.update(p.getProjectId(), pmMember.getMemberId(), "MEMBER", null, "교체"))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("새 PM");
        assertThatThrownBy(() -> service.update(p.getProjectId(), pmMember.getMemberId(), null, LocalDate.now(), "이탈"))
            .isInstanceOf(IllegalArgumentException.class);

        service.add(p.getProjectId(), newbie.getUserId(), "PM", null, "후임 PM");
        var r = service.update(p.getProjectId(), pmMember.getMemberId(), null, LocalDate.now(), "인사 이동");
        assertThat(r.active()).isFalse();
    }

    @Test
    @DisplayName("이탈일이 투입일보다 앞서면 거부")
    void leftBeforeJoined() {
        var added = service.add(p.getProjectId(), newbie.getUserId(), "MEMBER", LocalDate.of(2026, 6, 1), null);
        assertThatThrownBy(() -> service.update(p.getProjectId(), added.memberId(), null, LocalDate.of(2026, 5, 1), "r"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("관리 권한: PMO 가능(일반 사업), 팀장·참여자 불가, PMO도 기밀 사업은 불가")
    void managePermission() {
        AppUser pmo = user(em, "pmo", "D200", false, "ACTIVE", "PMO");
        loginAs(pmo);
        service.add(p.getProjectId(), newbie.getUserId(), "MEMBER", null, null);

        loginAs(user(em, "head", "D100", true, "ACTIVE"));
        assertThatThrownBy(() -> service.add(p.getProjectId(), newbie.getUserId(), "APPROVER", null, null))
            .isInstanceOf(AccessDeniedException.class);

        Project secret = project(em, "가상 기밀", "INTERNAL", "SECRET", "D100");
        loginAs(pmo);
        assertThatThrownBy(() -> service.add(secret.getProjectId(), newbie.getUserId(), "MEMBER", null, null))
            .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("사용자 검색: 재직자만, 이름 부분 일치 / 일반 참여자는 403")
    void searchUsers() {
        user(em, "검색퇴사", "D300", false, "RETIRED");
        var found = service.searchUsers("newbie");
        assertThat(found).extracting(MemberDtos.UserSummary::userId).contains(newbie.getUserId());
        assertThat(service.searchUsers("검색퇴사")).isEmpty();

        AppUser plain = activeUser(em, "plain", "D300");
        member(em, p, plain, "MEMBER");
        loginAs(plain);
        assertThatThrownBy(() -> service.searchUsers("newbie")).isInstanceOf(AccessDeniedException.class);
    }
}
