package com.example.projtrack.notify.channel;

import lombok.extern.slf4j.Slf4j;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Supplier;

/** 지금 켜진 채널 (모드가 off가 아닌 것). 메일은 off·log·smtp, 메신저는 off·log (웹훅은 IT 회신 뒤) */
@Slf4j
public class NotificationChannels {

    private final Map<String, NotificationChannel> byId;
    private final Map<String, String> modes;
    private final BiPredicate<String, String> accepts;

    public NotificationChannels(Map<String, NotificationChannel> byId, Map<String, String> modes) {
        this(byId, modes, (channel, address) -> true);
    }

    /** @param accepts (채널, 주소) → 보내도 되는지. 메일 허용 목록(개발 환경에서 실제 직원에게 나가지 않게) */
    public NotificationChannels(Map<String, NotificationChannel> byId, Map<String, String> modes,
                                BiPredicate<String, String> accepts) {
        this.byId = Collections.unmodifiableMap(new LinkedHashMap<>(byId));
        this.modes = Collections.unmodifiableMap(new LinkedHashMap<>(modes));
        this.accepts = accepts;
    }

    public static NotificationChannels from(NotifyProperties props) {
        return from(props, () -> SmtpMailChannel.from(props.mailOrEmpty()));
    }

    /** @param smtp 메일 모드가 smtp일 때만 부른다 (테스트는 가짜를 넘긴다) */
    public static NotificationChannels from(NotifyProperties props, Supplier<NotificationChannel> smtp) {
        Map<String, NotificationChannel> on = new LinkedHashMap<>();
        Map<String, String> modes = new LinkedHashMap<>();
        for (String ch : NotificationRouting.CHANNELS) {
            String mode = props.mode(ch);
            modes.put(ch, mode);
            switch (mode) {
                case "off" -> { }
                case "log" -> on.put(ch, new LogChannel(ch));
                case "smtp" -> {
                    if (!NotificationRouting.MAIL.equals(ch)) {
                        throw new IllegalStateException("smtp 모드는 메일 채널에만 쓸 수 있습니다: " + ch);
                    }
                    on.put(ch, smtp.get());
                }
                default -> throw new IllegalStateException(
                    "알림 채널 " + ch + ": 지원하지 않는 모드 '" + mode + "' (off·log·smtp)");
            }
        }
        NotifyProperties.Mail mail = props.mailOrEmpty();
        log.info("알림 채널: {}{}", modes, mail.restricted() ? " (메일 받는 사람 허용 목록 적용)" : "");
        return new NotificationChannels(on, modes,
            (channel, address) -> !NotificationRouting.MAIL.equals(channel) || mail.allows(address));
    }

    /** 이 채널로 이 주소에 보내도 되는지 (메일 허용 목록) */
    public boolean accepts(String channel, String address) {
        return accepts.test(channel, address);
    }

    public Set<String> available() {
        return byId.keySet();
    }

    public NotificationChannel get(String id) {
        return byId.get(id);
    }

    public String mode(String id) {
        return modes.getOrDefault(id, "off");
    }
}
