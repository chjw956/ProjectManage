package com.example.projtrack.notify.channel;

import lombok.extern.slf4j.Slf4j;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** 지금 켜진 채널 (모드가 off가 아닌 것). 6c에서 smtp·webhook 모드를 여기에 더한다 */
@Slf4j
public class NotificationChannels {

    private final Map<String, NotificationChannel> byId;
    private final Map<String, String> modes;

    public NotificationChannels(Map<String, NotificationChannel> byId, Map<String, String> modes) {
        this.byId = Collections.unmodifiableMap(new LinkedHashMap<>(byId));
        this.modes = Collections.unmodifiableMap(new LinkedHashMap<>(modes));
    }

    public static NotificationChannels from(NotifyProperties props) {
        Map<String, NotificationChannel> on = new LinkedHashMap<>();
        Map<String, String> modes = new LinkedHashMap<>();
        for (String ch : NotificationRouting.CHANNELS) {
            String mode = props.mode(ch);
            modes.put(ch, mode);
            switch (mode) {
                case "off" -> { }
                case "log" -> on.put(ch, new LogChannel(ch));
                default -> log.warn("알림 채널 {}: 지원하지 않는 모드 '{}' → 끔 (6b는 off·log만)", ch, mode);
            }
        }
        log.info("알림 채널: {}", modes);
        return new NotificationChannels(on, modes);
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
