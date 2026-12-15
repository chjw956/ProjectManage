package com.example.projtrack.notify.channel;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 알림 채널 설정 (slice-notify.md §B·§K, 결정 N-6·N-7).
 * <pre>
 * notify:
 *   channels:
 *     mail: { mode: off }        # off | log | smtp
 *     messenger: { mode: off }   # off | log   (웹훅은 IT 회신 뒤)
 *   retention-days: 90
 *   mail:                         # mode: smtp 일 때 (접속 정보는 환경 변수·application-local.yml, 커밋 금지)
 *     host, port(25), username, password, from, from-name(ProjTrack),
 *     starttls(true), starttls-required(false), ssl-trust, timeout(10s),
 *     allowed-recipients: []      # 비우면 모두. 값이 있으면 이 주소·도메인(@example.com)에만 보낸다
 *     require-allowlist: false    # true면 smtp 모드에서 허용 목록이 비었을 때 시작 거부 (local 프로필 true)
 * </pre>
 */
@ConfigurationProperties("notify")
public record NotifyProperties(Map<String, Channel> channels, Integer retentionDays, Mail mail) {

    public record Channel(String mode) {}

    public record Mail(String host, Integer port, String username, String password, String from, String fromName,
                       Boolean starttls, Boolean starttlsRequired, String sslTrust, Duration timeout,
                       List<String> allowedRecipients, Boolean requireAllowlist) {

        public int portOrDefault() {
            return port == null ? 25 : port;
        }

        public String fromNameOrDefault() {
            return fromName == null || fromName.isBlank() ? "ProjTrack" : fromName.strip();
        }

        public Duration timeoutOrDefault() {
            return timeout == null || timeout.isZero() || timeout.isNegative() ? Duration.ofSeconds(10) : timeout;
        }

        /** 허용 목록이 비면 모두. 항목이 '@'로 시작하면 도메인, 아니면 주소 전체 (대소문자 무시) */
        public boolean allows(String address) {
            List<String> list = allowedRecipients == null ? List.of()
                : allowedRecipients.stream().filter(v -> v != null && !v.isBlank()).toList();
            if (list.isEmpty()) return true;
            if (address == null) return false;
            String a = address.strip().toLowerCase(Locale.ROOT);
            for (String v : list) {
                String e = v.strip().toLowerCase(Locale.ROOT);
                if (e.startsWith("@") ? a.endsWith(e) : a.equals(e)) return true;
            }
            return false;
        }

        public boolean restricted() {
            return allowedRecipients != null && allowedRecipients.stream().anyMatch(v -> v != null && !v.isBlank());
        }
    }

    /** 채널 모드 (없으면 off). 채널 ID는 MAIL·MESSENGER, 설정 키는 소문자 */
    public String mode(String channelId) {
        if (channels == null) return "off";
        Channel c = channels.get(channelId.toLowerCase());
        return c == null || c.mode() == null || c.mode().isBlank() ? "off" : c.mode().strip().toLowerCase();
    }

    public int retention() {
        return retentionDays == null || retentionDays < 1 ? 90 : retentionDays;
    }

    public Mail mailOrEmpty() {
        return mail == null ? new Mail(null, null, null, null, null, null, null, null, null, null, null, null) : mail;
    }
}
