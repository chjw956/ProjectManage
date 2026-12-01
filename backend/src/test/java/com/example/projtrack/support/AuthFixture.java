package com.example.projtrack.support;

import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.domain.AppUserRole;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.domain.ProjectMember;
import jakarta.persistence.EntityManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 권한 테스트용 가상 사용자·참여·로그인 헬퍼. 사용자명은 테스트 간 충돌하지 않게 접미사를 붙인다.
 */
public final class AuthFixture {

    private AuthFixture() {}

    public static AppUser user(EntityManager em, String name, String deptCode, boolean deptHead,
                               String status, String... globalRoles) {
        AppUser u = newUser(name, deptCode, deptHead, status);
        em.persist(u);
        for (String r : globalRoles) {
            em.persist(new AppUserRole(u.getUserId(), r));
        }
        em.flush();
        return u;
    }

    public static AppUser activeUser(EntityManager em, String name, String deptCode) {
        return user(em, name, deptCode, false, "ACTIVE");
    }

    /** 영속화하지 않은 사용자 (리포지토리로 커밋해야 하는 테스트용) */
    public static AppUser newUser(String name, String deptCode, boolean deptHead, String status) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        AppUser u = new AppUser();
        u.setUsername(name + "-" + suffix);
        u.setDisplayName(name);
        u.setEmail(name + "-" + suffix + "@example.internal");
        u.setDeptCode(deptCode);
        u.setDept("가상부서-" + deptCode);
        u.setDeptHead(deptHead);
        u.setEmploymentStatus(status);
        return u;
    }

    public static Project project(EntityManager em, String name, String type, String securityLevel, String ownerDept) {
        Project p = new Project();
        p.setName(name);
        p.setType(type);
        p.setSecurityLevel(securityLevel);
        p.setOwnerDeptCode(ownerDept);
        em.persist(p);
        em.flush();
        return p;
    }

    public static ProjectMember member(EntityManager em, Project p, AppUser u, String role) {
        return member(em, p, u, role, null);
    }

    public static ProjectMember member(EntityManager em, Project p, AppUser u, String role, LocalDate leftAt) {
        ProjectMember m = new ProjectMember();
        m.setProject(p);
        m.setUserId(u.getUserId());
        m.setRole(role);
        m.setJoinedAt(LocalDate.of(2026, 1, 1));
        m.setLeftAt(leftAt);
        em.persist(m);
        em.flush();
        return m;
    }

    public static void loginAs(AppUser u) {
        loginAs(u.getUsername());
    }

    public static void loginAs(String username) {
        SecurityContextHolder.getContext().setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                username, null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    public static void logout() {
        SecurityContextHolder.clearContext();
    }
}
