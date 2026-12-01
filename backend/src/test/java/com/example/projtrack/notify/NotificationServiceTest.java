package com.example.projtrack.notify;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.notify.dto.NotificationResponse;
import com.example.projtrack.support.AuthFixture;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.NoSuchElementException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class NotificationServiceTest {

    @Autowired NotificationService service;
    @PersistenceContext EntityManager em;

    @AfterEach
    void tearDown() {
        AuthFixture.logout();
    }

    @Test
    @DisplayName("본인 알림만 조회, unread 필터, 읽음 처리")
    void listAndRead() {
        AppUser me = AuthFixture.activeUser(em, "me", "D100");
        AppUser other = AuthFixture.activeUser(em, "other", "D100");
        service.send(List.of(me.getUserId(), me.getUserId()), null, "MEMBER_DEPT_CHANGED", "가상 알림 1");
        service.send(List.of(other.getUserId()), null, "PM_REVOKED", "가상 알림 2");
        em.flush();

        AuthFixture.loginAs(me);
        List<NotificationResponse> mine = service.listMine(true);
        assertThat(mine).singleElement()                       // 중복 수신자는 1건만
            .satisfies(n -> assertThat(n.message()).isEqualTo("가상 알림 1"));

        service.markRead(mine.get(0).notificationId());
        em.flush();
        assertThat(service.listMine(true)).isEmpty();
        assertThat(service.listMine(false)).hasSize(1);
    }

    @Test
    @DisplayName("다른 사람의 알림 읽음 처리 → 404")
    void cannotReadOthers() {
        AppUser me = AuthFixture.activeUser(em, "me2", "D100");
        AppUser other = AuthFixture.activeUser(em, "other2", "D100");
        service.send(List.of(other.getUserId()), null, "PM_REVOKED", "남의 알림");
        em.flush();

        AuthFixture.loginAs(other);
        Long id = service.listMine(false).get(0).notificationId();

        AuthFixture.loginAs(me);
        assertThatThrownBy(() -> service.markRead(id)).isInstanceOf(NoSuchElementException.class);
    }

    @Test
    @DisplayName("모두 읽음: 내 읽지 않은 알림만 처리, 남의 알림은 그대로")
    void markAllRead() {
        AppUser me = AuthFixture.activeUser(em, "me3", "D100");
        AppUser other = AuthFixture.activeUser(em, "other3", "D100");
        service.send(List.of(me.getUserId()), null, "MEMBER_ADDED", "가상 1");
        service.send(List.of(me.getUserId()), null, "TASK_ASSIGNED", "가상 2");
        service.send(List.of(other.getUserId()), null, "MEMBER_ADDED", "가상 3");
        em.flush();

        AuthFixture.loginAs(me);
        assertThat(service.markAllRead()).isEqualTo(2);
        assertThat(service.listMine(true)).isEmpty();

        AuthFixture.loginAs(other);
        assertThat(service.listMine(true)).hasSize(1);
    }
}
