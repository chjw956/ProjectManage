package com.example.projtrack.notify;

import com.example.projtrack.notify.channel.NotificationRouting;
import com.example.projtrack.notify.channel.NotificationRouting.Recipient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 수신 판정 규칙 (slice-notify.md §D·§E, 결정 N-2·N-3·N-4) */
class NotificationRoutingTest {

    static final Set<String> BOTH = Set.of("MAIL", "MESSENGER");
    Recipient kim = new Recipient(1L, "kminj", "kminj@example.internal", true);

    @Test
    @DisplayName("기본값: 배정은 메일·메신저 켬, 관찰 댓글은 둘 다 끔, 미작성 알림은 메신저만")
    void defaults() {
        assertThat(NotificationRouting.wants("TASK_ASSIGNED", "MAIL", null)).isTrue();
        assertThat(NotificationRouting.wants("TASK_ASSIGNED", "MESSENGER", null)).isTrue();
        assertThat(NotificationRouting.wants("COMMENT_ADDED", "MAIL", null)).isFalse();
        assertThat(NotificationRouting.wants("COMMENT_ADDED", "MESSENGER", null)).isFalse();
        assertThat(NotificationRouting.wants("WEEKLY_REMINDER", "MAIL", null)).isFalse();
        assertThat(NotificationRouting.wants("WEEKLY_REMINDER", "MESSENGER", null)).isTrue();
    }

    @Test
    @DisplayName("사용자 설정이 기본값을 이긴다. 단 의무 일정·PM 공백 메일은 잠금")
    void overridesAndLocks() {
        assertThat(NotificationRouting.wants("MENTIONED", "MAIL", false)).isFalse();
        assertThat(NotificationRouting.wants("COMMENT_ADDED", "MAIL", true)).isTrue();
        assertThat(NotificationRouting.wants("OBLIGATION_DUE", "MAIL", false)).isTrue();
        assertThat(NotificationRouting.wants("PM_REVOKED", "MAIL", false)).isTrue();
        assertThat(NotificationRouting.wants("OBLIGATION_DUE", "MESSENGER", false)).isFalse();   // 메신저는 끌 수 있다
        assertThat(NotificationRouting.locked("OBLIGATION_DUE", "MAIL")).isTrue();
        assertThat(NotificationRouting.locked("OBLIGATION_DUE", "MESSENGER")).isFalse();
    }

    @Test
    @DisplayName("모르는 유형·채널은 보내지 않는다")
    void unknown() {
        assertThat(NotificationRouting.wants("NEW_TYPE", "MAIL", true)).isFalse();
        assertThat(NotificationRouting.wants("MENTIONED", "SMS", true)).isFalse();
    }

    @Test
    @DisplayName("대상: 켜진 채널만, 재직자만, 메일은 주소가 있을 때만")
    void route() {
        Recipient noMail = new Recipient(2L, "parkth", " ", true);
        Recipient retired = new Recipient(3L, "old", "old@example.internal", false);
        var targets = NotificationRouting.route("MENTIONED", List.of(kim, noMail, retired), Set.of("MAIL"), Map.of());
        assertThat(targets).extracting(t -> t.recipient().userId() + ":" + t.channel() + ":" + t.address())
            .containsExactly("1:MAIL:kminj@example.internal");

        var both = NotificationRouting.route("MENTIONED", List.of(kim, noMail), BOTH,
            Map.of(new NotificationRouting.PrefKey(1L, "MESSENGER"), false));
        assertThat(both).extracting(t -> t.recipient().userId() + ":" + t.channel() + ":" + t.address())
            .containsExactly("1:MAIL:kminj@example.internal", "2:MESSENGER:parkth");
    }

    @Test
    @DisplayName("내용: 사업명·메시지·링크. 기밀 사업은 사업명·메시지 없이 링크만")
    void content() {
        var normal = NotificationRouting.compose("TASK_ASSIGNED", "가상 데이터 플랫폼", false,
            "업무 '설계'의 담당자로 지정되었습니다.", "http://pt.internal/projects/3/home", "http://pt.internal/me/notifications");
        assertThat(normal.subject()).isEqualTo("[ProjTrack] 업무 배정 · 가상 데이터 플랫폼");
        assertThat(normal.body()).contains("업무 '설계'의 담당자로 지정되었습니다.")
            .contains("http://pt.internal/projects/3/home").contains("http://pt.internal/me/notifications");

        var secret = NotificationRouting.compose("TASK_ASSIGNED", "가상 기밀 과제", true,
            "업무 '소재 배합'의 담당자로 지정되었습니다.", "http://pt.internal/projects/7/home", "http://pt.internal/me/notifications");
        assertThat(secret.subject()).isEqualTo("[ProjTrack] 기밀 사업 알림이 있습니다");
        assertThat(secret.subject() + secret.body()).doesNotContain("가상 기밀 과제").doesNotContain("소재 배합")
            .contains("http://pt.internal/projects/7/home");

        var noProject = NotificationRouting.compose("PM_REVOKED", null, false, "PM 공백", "http://pt.internal/me/work", "s");
        assertThat(noProject.subject()).isEqualTo("[ProjTrack] PM 공백");
    }

    @Test
    @DisplayName("재시도 간격: 5·30·120분, 네 번째 실패면 끝")
    void retry() {
        assertThat(NotificationRouting.retryDelayMinutes(1)).isEqualTo(5);
        assertThat(NotificationRouting.retryDelayMinutes(2)).isEqualTo(30);
        assertThat(NotificationRouting.retryDelayMinutes(3)).isEqualTo(120);
        assertThat(NotificationRouting.retryDelayMinutes(4)).isNull();
        assertThatThrownBy(() -> NotificationRouting.retryDelayMinutes(0)).isInstanceOf(IllegalArgumentException.class);
    }
}
