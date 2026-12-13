package com.example.projtrack.notify.channel;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

/**
 * 알림 채널 설정 (slice-notify.md §B, 결정 N-6·N-7).
 * <pre>
 * notify:
 *   channels:
 *     mail: { mode: off }        # off | log   (6c: smtp)
 *     messenger: { mode: off }   # off | log   (6c: webhook)
 *   retention-days: 90
 * </pre>
 */
@ConfigurationProperties("notify")
public record NotifyProperties(Map<String, Channel> channels, Integer retentionDays) {

    public record Channel(String mode) {}

    /** 채널 모드 (없으면 off). 채널 ID는 MAIL·MESSENGER, 설정 키는 소문자 */
    public String mode(String channelId) {
        if (channels == null) return "off";
        Channel c = channels.get(channelId.toLowerCase());
        return c == null || c.mode() == null || c.mode().isBlank() ? "off" : c.mode().strip().toLowerCase();
    }

    public int retention() {
        return retentionDays == null || retentionDays < 1 ? 90 : retentionDays;
    }
}
