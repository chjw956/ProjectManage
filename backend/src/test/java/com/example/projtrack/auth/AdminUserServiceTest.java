package com.example.projtrack.auth;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.audit.AuditLogRepository;
import com.example.projtrack.auth.domain.AppUser;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 전역 역할 지정 (SYS_ADMIN) */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class AdminUserServiceTest {

    @Autowired AdminUserService service;
    @Autowired AuditLogRepository auditRepo;
    @PersistenceContext EntityManager em;

    @AfterEach
    void tearDown() {
        logout();
    }

    @Test
    @DisplayName("SYS_ADMIN이 PMO 지정 → 역할 반영, 감사 ROLE_CHANGED (이전·이후·사유)")
    void setPmo() {
        AppUser admin = user(em, "sa", "D900", false, "ACTIVE", "SYS_ADMIN");
        AppUser target = activeUser(em, "target", "D200");
        loginAs(admin);

        var r = service.setRoles(target.getUserId(), List.of("PMO"), "연구지원팀 PMO 지정");

        assertThat(r.roles()).containsExactly("PMO");
        assertThat(auditRepo.findByActorUserIdOrderByOccurredAtDesc(admin.getUserId())).singleElement()
            .satisfies(a -> {
                assertThat(a.getAction()).isEqualTo("ROLE_CHANGED");
                assertThat(a.getDetail()).contains("PMO").contains("연구지원팀 PMO 지정");
            });
    }

    @Test
    @DisplayName("거부: SYS_ADMIN 아님 403 / 알 수 없는 역할 400 / 자기 SYS_ADMIN 해제 400")
    void validation() {
        AppUser admin = user(em, "sa2", "D900", false, "ACTIVE", "SYS_ADMIN");
        AppUser target = activeUser(em, "target2", "D200");

        loginAs(user(em, "pmo", "D200", false, "ACTIVE", "PMO"));
        assertThatThrownBy(() -> service.setRoles(target.getUserId(), List.of("PMO"), "r"))
            .isInstanceOf(AccessDeniedException.class);

        loginAs(admin);
        assertThatThrownBy(() -> service.setRoles(target.getUserId(), List.of("ADMIN"), "r"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.setRoles(admin.getUserId(), List.of(), "r"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("검색: SYS_ADMIN만")
    void search() {
        loginAs(user(em, "sa3", "D900", false, "ACTIVE", "SYS_ADMIN"));
        AppUser target = activeUser(em, "찾을사람", "D200");
        assertThat(service.search("찾을사람")).extracting(r -> r.userId()).contains(target.getUserId());

        loginAs(activeUser(em, "plain", "D200"));
        assertThatThrownBy(() -> service.search("")).isInstanceOf(AccessDeniedException.class);
    }
}
