package com.example.projtrack.notify;

import com.example.projtrack.notify.channel.LogChannel;
import com.example.projtrack.notify.channel.NotificationChannel;
import com.example.projtrack.notify.channel.NotificationChannels;
import com.example.projtrack.notify.channel.NotifyProperties;
import com.example.projtrack.notify.channel.SmtpMailChannel;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** SMTP 메일 채널·채널 구성·받는 사람 허용 목록 (slice-notify.md §K). 실제 SMTP 서버 없이 검사한다 */
class SmtpMailChannelTest {

    static NotifyProperties.Mail mail(String host, String from, List<String> allowed, Boolean requireAllowlist) {
        return new NotifyProperties.Mail(host, 25, "projtrack-svc", "가상비밀번호", from, null, null, null, null,
            Duration.ofSeconds(7), allowed, requireAllowlist);
    }

    static NotifyProperties props(String mailMode, NotifyProperties.Mail mail) {
        return new NotifyProperties(Map.of("mail", new NotifyProperties.Channel(mailMode),
            "messenger", new NotifyProperties.Channel("off")), 90, mail);
    }

    static NotificationChannel.OutgoingMessage msg(String to) {
        return new NotificationChannel.OutgoingMessage(1L, to, "kminj", "TASK_ASSIGNED",
            "[ProjTrack] 업무 배정 · 가상 사업", "업무 '가상 설계'의 담당자로 지정되었습니다.\n\n바로 가기: http://x/projects/1/home");
    }

    @Test
    @DisplayName("UTF-8 일반 텍스트로 보낸다: 보내는 사람 이름, 받는 사람, 한글 제목·본문")
    void composesMessage() throws Exception {
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        var channel = new SmtpMailChannel(sender, new InternetAddress("noreply@example.internal", "ProjTrack", "UTF-8"));

        channel.deliver(msg("kminj@example.internal"));

        var captor = org.mockito.ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(captor.capture());
        MimeMessage m = captor.getValue();
        m.saveChanges();
        assertThat(((InternetAddress) m.getFrom()[0]).getAddress()).isEqualTo("noreply@example.internal");
        assertThat(((InternetAddress) m.getFrom()[0]).getPersonal()).isEqualTo("ProjTrack");
        assertThat(m.getRecipients(Message.RecipientType.TO)).extracting(Object::toString)
            .containsExactly("kminj@example.internal");
        assertThat(m.getSubject()).isEqualTo("[ProjTrack] 업무 배정 · 가상 사업");
        assertThat((String) m.getContent()).contains("담당자로 지정").contains("/projects/1/home");
        assertThat(m.getContentType()).containsIgnoringCase("text/plain").containsIgnoringCase("UTF-8");
    }

    @Test
    @DisplayName("SMTP 실패는 예외로 올린다 → 디스패처가 재시도")
    void failurePropagates() throws Exception {
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        doThrow(new MailSendException("가상 SMTP 연결 거부")).when(sender).send(any(MimeMessage.class));
        var channel = new SmtpMailChannel(sender, new InternetAddress("noreply@example.internal"));
        assertThatThrownBy(() -> channel.deliver(msg("kminj@example.internal"))).hasMessageContaining("연결 거부");
    }

    @Test
    @DisplayName("서버 주소·보내는 주소가 없거나 형식이 틀리면 시작을 거부한다")
    void requiredSettings() {
        assertThatThrownBy(() -> SmtpMailChannel.from(mail("", "noreply@example.internal", null, null)))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("notify.mail.host");
        assertThatThrownBy(() -> SmtpMailChannel.from(mail("smtp.example.internal", " ", null, null)))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("notify.mail.from");
        assertThatThrownBy(() -> SmtpMailChannel.from(mail("smtp.example.internal", "주소 아님", null, null)))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("형식");
        assertThat(SmtpMailChannel.from(mail("smtp.example.internal", "noreply@example.internal", null, null)).id())
            .isEqualTo("MAIL");
    }

    @Test
    @DisplayName("허용 목록 필수 환경(local)에서는 목록 없이 smtp를 켤 수 없다")
    void requireAllowlist() {
        assertThatThrownBy(() -> SmtpMailChannel.from(mail("smtp.example.internal", "noreply@example.internal", List.of(), true)))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("allowed-recipients");
        assertThat(SmtpMailChannel.from(mail("smtp.example.internal", "noreply@example.internal",
            List.of("me@example.internal"), true))).isNotNull();
    }

    @Test
    @DisplayName("접속 설정: 계정이 있으면 인증, STARTTLS 기본 켬(필수 아님), 시간 제한")
    void connectionProperties() {
        JavaMailSenderImpl s = SmtpMailChannel.mailSender(mail("smtp.example.internal", "noreply@example.internal", null, null));
        assertThat(s.getHost()).isEqualTo("smtp.example.internal");
        assertThat(s.getPort()).isEqualTo(25);
        assertThat(s.getUsername()).isEqualTo("projtrack-svc");
        assertThat(s.getJavaMailProperties())
            .containsEntry("mail.smtp.auth", "true")
            .containsEntry("mail.smtp.starttls.enable", "true")
            .containsEntry("mail.smtp.starttls.required", "false")
            .containsEntry("mail.smtp.connectiontimeout", "7000")
            .containsEntry("mail.smtp.timeout", "7000")
            .containsEntry("mail.smtp.writetimeout", "7000");
    }

    @Test
    @DisplayName("허용 목록: 비면 모두, 주소 전체 또는 @도메인, 대소문자 무시")
    void allowlist() {
        assertThat(mail("h", "f@x.y", null, null).allows("any@example.internal")).isTrue();
        var m = mail("h", "f@x.y", List.of("Me@Example.internal", "@test.example"), null);
        assertThat(m.allows("me@example.internal")).isTrue();
        assertThat(m.allows("kim@test.example")).isTrue();
        assertThat(m.allows("kim@example.internal")).isFalse();
        assertThat(m.allows("kim@nottest.example.com")).isFalse();
        assertThat(m.restricted()).isTrue();
    }

    @Test
    @DisplayName("채널 구성: smtp 모드면 SMTP 채널, 메신저 smtp·모르는 모드는 시작 거부, 허용 목록은 메일에만")
    void channels() {
        var smtp = new LogChannel("MAIL");
        var chs = NotificationChannels.from(props("smtp", mail("h", "f@x.y", List.of("@example.internal"), null)), () -> smtp);
        assertThat(chs.get("MAIL")).isSameAs(smtp);
        assertThat(chs.mode("MAIL")).isEqualTo("smtp");
        assertThat(chs.available()).containsExactly("MAIL");
        assertThat(chs.accepts("MAIL", "a@example.internal")).isTrue();
        assertThat(chs.accepts("MAIL", "a@other.example")).isFalse();
        assertThat(chs.accepts("MESSENGER", "a@other.example")).isTrue();

        assertThatThrownBy(() -> NotificationChannels.from(new NotifyProperties(
            Map.of("messenger", new NotifyProperties.Channel("smtp")), 90, null), () -> smtp))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> NotificationChannels.from(props("smpt", null), () -> smtp))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("smpt");
        assertThat(NotificationChannels.from(props("off", null), () -> { throw new AssertionError("부르면 안 됨"); })
            .available()).isEmpty();
    }
}
