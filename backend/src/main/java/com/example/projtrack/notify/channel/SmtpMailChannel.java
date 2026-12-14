package com.example.projtrack.notify.channel;

import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;

import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * 사내 SMTP 메일 채널 (slice-notify.md §K). UTF-8 일반 텍스트.
 * 실패하면 예외를 던져 디스패처가 재시도한다. 로그에는 받는 사람 계정·유형만 (주소·본문 없음).
 */
@Slf4j
public class SmtpMailChannel implements NotificationChannel {

    private final JavaMailSender sender;
    private final InternetAddress from;

    public SmtpMailChannel(JavaMailSender sender, InternetAddress from) {
        this.sender = sender;
        this.from = from;
    }

    /** 설정으로 만든다. 서버 주소·보내는 주소가 없으면 시작을 거부한다 (조용히 안 나가는 상태 방지) */
    public static SmtpMailChannel from(NotifyProperties.Mail cfg) {
        if (cfg.host() == null || cfg.host().isBlank()) {
            throw new IllegalStateException("notify.channels.mail.mode=smtp 인데 notify.mail.host(SMTP 서버)가 비어 있습니다");
        }
        if (cfg.from() == null || cfg.from().isBlank()) {
            throw new IllegalStateException("notify.channels.mail.mode=smtp 인데 notify.mail.from(보내는 주소)이 비어 있습니다");
        }
        if (Boolean.TRUE.equals(cfg.requireAllowlist()) && !cfg.restricted()) {
            throw new IllegalStateException("이 환경은 notify.mail.allowed-recipients(받는 사람 허용 목록)가 있어야 smtp를 켤 수 있습니다. "
                + "개발 DB의 실제 직원 메일로 알림이 나가지 않게 하기 위해서입니다");
        }
        InternetAddress from;
        try {
            from = new InternetAddress(cfg.from().strip(), cfg.fromNameOrDefault(), StandardCharsets.UTF_8.name());
            from.validate();
        } catch (Exception e) {
            throw new IllegalStateException("notify.mail.from 형식이 올바르지 않습니다: " + e.getMessage(), e);
        }
        return new SmtpMailChannel(mailSender(cfg), from);
    }

    /** 접속 설정 (테스트에서 속성 확인용으로 공개) */
    public static JavaMailSenderImpl mailSender(NotifyProperties.Mail cfg) {
        JavaMailSenderImpl s = new JavaMailSenderImpl();
        s.setHost(cfg.host().strip());
        s.setPort(cfg.portOrDefault());
        s.setDefaultEncoding(StandardCharsets.UTF_8.name());
        boolean auth = cfg.username() != null && !cfg.username().isBlank();
        if (auth) {
            s.setUsername(cfg.username().strip());
            s.setPassword(cfg.password());
        }
        String timeout = String.valueOf(cfg.timeoutOrDefault().toMillis());
        Properties p = s.getJavaMailProperties();
        p.put("mail.transport.protocol", "smtp");
        p.put("mail.smtp.auth", String.valueOf(auth));
        p.put("mail.smtp.starttls.enable", String.valueOf(!Boolean.FALSE.equals(cfg.starttls())));
        p.put("mail.smtp.starttls.required", String.valueOf(Boolean.TRUE.equals(cfg.starttlsRequired())));
        if (cfg.sslTrust() != null && !cfg.sslTrust().isBlank()) {
            p.put("mail.smtp.ssl.trust", cfg.sslTrust().strip());
        }
        p.put("mail.smtp.connectiontimeout", timeout);
        p.put("mail.smtp.timeout", timeout);
        p.put("mail.smtp.writetimeout", timeout);
        return s;
    }

    @Override
    public String id() {
        return NotificationRouting.MAIL;
    }

    @Override
    public void deliver(OutgoingMessage m) throws Exception {
        MimeMessage msg = sender.createMimeMessage();
        MimeMessageHelper h = new MimeMessageHelper(msg, false, StandardCharsets.UTF_8.name());
        h.setFrom(from);
        h.setTo(m.address());
        h.setSubject(m.subject());
        h.setText(m.body(), false);
        sender.send(msg);
        log.info("메일 발송: delivery={}, to={}, type={}", m.deliveryId(), m.recipientUsername(), m.type());
    }
}
