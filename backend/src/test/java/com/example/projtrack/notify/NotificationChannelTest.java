package com.example.projtrack.notify;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.notify.channel.LogChannel;
import com.example.projtrack.notify.channel.NotificationChannel;
import com.example.projtrack.notify.channel.NotificationChannels;
import com.example.projtrack.notify.channel.NotificationDispatcher;
import com.example.projtrack.notify.dto.NotificationSettingsDtos.Change;
import com.example.projtrack.notify.dto.NotificationSettingsDtos.TestMailRequest;
import com.example.projtrack.notify.dto.NotificationSettingsDtos.UpdateRequest;
import com.example.projtrack.project.domain.Project;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 알림 채널 6b (slice-notify.md, 결정 N-1~N-4). 커밋 뒤 발송을 보려고 테스트 트랜잭션을 쓰지 않는다.
 * 메신저는 기록용 채널(실패하게 바꿀 수 있음), 메일은 가짜(로그) 채널.
 * 메일 받는 사람 허용 목록: 'nblk-'로 시작하는 주소는 받지 않는다 (§K).
 */
@SpringBootTest(properties = {"notify.dispatch.enabled=false", "notify.dispatch.async=false"})
@Import({TestcontainersConfiguration.class, NotificationChannelTest.Channels.class})
class NotificationChannelTest {

    /** 메신저 대신 받은 메시지를 모으고, fail이 true면 실패한다 */
    static class RecordingChannel implements NotificationChannel {
        final List<OutgoingMessage> received = new CopyOnWriteArrayList<>();
        volatile boolean fail;
        @Override public String id() { return "MESSENGER"; }
        @Override public void deliver(OutgoingMessage m) throws Exception {
            if (fail) throw new java.io.IOException("가상 메신저 서버 응답 없음");
            received.add(m);
        }
    }

    static final RecordingChannel MESSENGER = new RecordingChannel();

    @TestConfiguration
    static class Channels {
        @Bean
        @Primary
        NotificationChannels testChannels() {
            return new NotificationChannels(Map.of("MAIL", new LogChannel("MAIL"), "MESSENGER", MESSENGER),
                Map.of("MAIL", "log", "MESSENGER", "test"),
                (channel, address) -> !"MAIL".equals(channel) || !address.startsWith("nblk-"));
        }
    }

    @Autowired NotificationService notificationService;
    @Autowired NotificationSettingsService settings;
    @Autowired NotificationDispatcher dispatcher;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager txManager;
    @PersistenceContext EntityManager em;

    AppUser kim;
    AppUser park;
    AppUser admin;
    Project normal;
    Project secret;

    <T> T inTx(Supplier<T> s) {
        return new TransactionTemplate(txManager).execute(st -> s.get());
    }

    @BeforeEach
    void setUp() {
        MESSENGER.received.clear();
        MESSENGER.fail = false;
        inTx(() -> {
            kim = activeUser(em, "nkim", "D797");
            park = activeUser(em, "npark", "D797");
            admin = user(em, "nadm", "D797", false, "ACTIVE", "SYS_ADMIN");
            normal = project(em, "가상 알림 사업", "INTERNAL", "NORMAL", "D797");
            secret = project(em, "가상 기밀 알림 사업", "INTERNAL", "SECRET", "D797");
            return null;
        });
    }

    @AfterEach
    void tearDown() {
        logout();
    }

    private List<Map<String, Object>> deliveries(Long userId) {
        return jdbc.queryForList("SELECT d.channel, d.status, d.attempts, d.address, n.type FROM notification_delivery d "
            + "JOIN notification n ON n.notification_id = d.notification_id WHERE d.recipient_id = ? ORDER BY d.delivery_id", userId);
    }

    @Test
    @DisplayName("커밋되면 기본 설정대로 메일·메신저로 보낸다")
    void sendAfterCommit() {
        inTx(() -> { notificationService.send(List.of(kim.getUserId()), normal.getProjectId(), "TASK_ASSIGNED",
            "업무 '가상 설계'의 담당자로 지정되었습니다."); return null; });

        assertThat(deliveries(kim.getUserId())).extracting(r -> r.get("channel") + ":" + r.get("status"))
            .containsExactly("MAIL:SENT", "MESSENGER:SENT");
        assertThat(deliveries(kim.getUserId()).get(0).get("address")).isEqualTo(kim.getEmail());
        assertThat(MESSENGER.received).singleElement().satisfies(m -> {
            assertThat(m.address()).isEqualTo(kim.getUsername());
            assertThat(m.subject()).isEqualTo("[ProjTrack] 업무 배정 · 가상 알림 사업");
            assertThat(m.body()).contains("/projects/" + normal.getProjectId() + "/home");
        });
    }

    @Test
    @DisplayName("업무가 롤백되면 알림도 발송도 없다")
    void rollback() {
        try {
            inTx(() -> {
                notificationService.send(List.of(kim.getUserId()), normal.getProjectId(), "MENTIONED", "가상 멘션");
                throw new IllegalStateException("업무 실패");
            });
        } catch (IllegalStateException ignored) { }
        assertThat(deliveries(kim.getUserId())).isEmpty();
        assertThat(MESSENGER.received).isEmpty();
    }

    @Test
    @DisplayName("수신 설정: 끈 채널은 안 보내고, 잦은 댓글 알림은 기본 끔, 의무 일정 메일은 못 끔")
    void preferences() {
        loginAs(kim);
        settings.update(new UpdateRequest(List.of(new Change("MENTIONED", "MESSENGER", false))));
        assertThatThrownBy(() -> settings.update(new UpdateRequest(List.of(new Change("OBLIGATION_DUE", "MAIL", false)))))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("끌 수 없습니다");

        inTx(() -> {
            notificationService.send(List.of(kim.getUserId()), normal.getProjectId(), "MENTIONED", "가상 멘션");
            notificationService.send(List.of(kim.getUserId()), normal.getProjectId(), "COMMENT_ADDED", "가상 댓글");
            notificationService.send(List.of(kim.getUserId()), normal.getProjectId(), "OBLIGATION_DUE", "가상 기한");
            return null;
        });
        assertThat(deliveries(kim.getUserId())).extracting(r -> r.get("type") + ":" + r.get("channel"))
            .containsExactly("MENTIONED:MAIL", "OBLIGATION_DUE:MAIL", "OBLIGATION_DUE:MESSENGER");

        var mine = settings.mine();
        assertThat(mine.items()).filteredOn(i -> i.type().equals("MENTIONED")).singleElement()
            .satisfies(i -> { assertThat(i.mail()).isTrue(); assertThat(i.messenger()).isFalse(); });
        assertThat(mine.items()).filteredOn(i -> i.type().equals("OBLIGATION_DUE")).singleElement()
            .satisfies(i -> assertThat(i.mailLocked()).isTrue());

        // 기본값으로 되돌리면 저장 행을 지운다
        settings.update(new UpdateRequest(List.of(new Change("MENTIONED", "MESSENGER", true))));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_preference WHERE user_id = ?",
            Long.class, kim.getUserId())).isZero();
    }

    @Test
    @DisplayName("기밀 사업 알림은 사업명·내용 없이 링크만")
    void secretContent() {
        inTx(() -> { notificationService.send(List.of(kim.getUserId()), secret.getProjectId(), "TASK_ASSIGNED",
            "업무 '가상 소재 배합'의 담당자로 지정되었습니다."); return null; });
        assertThat(MESSENGER.received).singleElement().satisfies(m -> {
            assertThat(m.subject()).isEqualTo("[ProjTrack] 기밀 사업 알림이 있습니다");
            assertThat(m.subject() + m.body()).doesNotContain("가상 기밀 알림 사업").doesNotContain("소재 배합");
        });
    }

    @Test
    @DisplayName("실패하면 5·30·120분 뒤 다시, 네 번째 실패면 FAILED. 관리자가 다시 보내면 감사 로그")
    void retryAndFail() {
        MESSENGER.fail = true;
        inTx(() -> { notificationService.send(List.of(park.getUserId()), normal.getProjectId(), "MENTIONED", "가상"); return null; });
        assertThat(deliveries(park.getUserId())).filteredOn(r -> r.get("channel").equals("MESSENGER")).singleElement()
            .satisfies(r -> { assertThat(r.get("status")).isEqualTo("PENDING"); assertThat(r.get("attempts")).isEqualTo(1); });
        Long id = jdbc.queryForObject("SELECT delivery_id FROM notification_delivery WHERE recipient_id = ? AND channel = 'MESSENGER'",
            Long.class, park.getUserId());
        assertThat(jdbc.queryForObject("SELECT next_attempt_at > now() + interval '4 minutes' FROM notification_delivery WHERE delivery_id = ?",
            Boolean.class, id)).isTrue();

        for (int i = 0; i < 3; i++) {
            jdbc.update("UPDATE notification_delivery SET next_attempt_at = now() - interval '1 minute' WHERE delivery_id = ?", id);
            dispatcher.dispatch(List.of(id));
        }
        assertThat(jdbc.queryForMap("SELECT status, attempts, last_error FROM notification_delivery WHERE delivery_id = ?", id))
            .containsEntry("status", "FAILED").containsEntry("attempts", 4).containsEntry("last_error", "가상 메신저 서버 응답 없음");

        loginAs(park);
        assertThatThrownBy(() -> settings.channelStatus()).isInstanceOf(AccessDeniedException.class);

        loginAs(admin);
        assertThat(settings.channelStatus()).filteredOn(s -> s.channel().equals("MESSENGER")).singleElement()
            .satisfies(s -> { assertThat(s.failed()).isGreaterThanOrEqualTo(1); assertThat(s.lastError()).isNotNull(); });
        MESSENGER.fail = false;
        assertThat(inTx(() -> settings.retryFailed("MESSENGER")).requeued()).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM notification_delivery WHERE delivery_id = ?", String.class, id))
            .isEqualTo("SENT");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'NOTIFY_RETRY' AND actor_user_id = ?",
            Long.class, admin.getUserId())).isEqualTo(1);
    }

    @Test
    @DisplayName("퇴사자·주소 없는 사람에게는 바깥 채널로 보내지 않는다 (앱 내 알림은 만든다)")
    void inactiveOrNoAddress() {
        AppUser retired = inTx(() -> user(em, "nret", "D797", false, "RETIRED"));
        inTx(() -> { notificationService.send(List.of(retired.getUserId()), normal.getProjectId(), "MENTIONED", "가상"); return null; });
        assertThat(deliveries(retired.getUserId())).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification WHERE recipient_id = ?", Long.class,
            retired.getUserId())).isEqualTo(1);
    }

    @Test
    @DisplayName("메일 받는 사람 허용 목록 밖이면 메일 발송 행을 만들지 않는다 (메신저는 그대로)")
    void mailAllowlist() {
        AppUser blocked = inTx(() -> activeUser(em, "nblk", "D797"));
        inTx(() -> { notificationService.send(List.of(blocked.getUserId()), normal.getProjectId(), "MENTIONED", "가상"); return null; });
        assertThat(deliveries(blocked.getUserId())).extracting(r -> r.get("channel")).containsExactly("MESSENGER");
    }

    @Test
    @DisplayName("테스트 메일: SYS_ADMIN만, 기본은 본인 주소, 허용 목록 밖 주소는 400, 감사 로그 NOTIFY_TEST")
    void testMail() {
        loginAs(park);
        assertThatThrownBy(() -> settings.testMail(new TestMailRequest(null))).isInstanceOf(AccessDeniedException.class);

        loginAs(admin);
        var result = inTx(() -> settings.testMail(new TestMailRequest(null)));
        assertThat(result.sent()).isTrue();
        assertThat(result.mode()).isEqualTo("log");
        assertThat(result.error()).isNull();
        assertThatThrownBy(() -> settings.testMail(new TestMailRequest("nblk-x@example.internal")))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("허용 목록");
        assertThatThrownBy(() -> settings.testMail(new TestMailRequest("메일 아님")))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("형식");
        assertThat(jdbc.queryForObject("SELECT detail->>'self' FROM audit_log WHERE action = 'NOTIFY_TEST' AND actor_user_id = ?",
            String.class, admin.getUserId())).isEqualTo("true");
    }
}
