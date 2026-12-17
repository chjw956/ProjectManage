package com.example.projtrack.notify.channel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 메일·메신저 수신 판정과 내용 (docs/plans/slice-notify.md §D·§E, 결정 N-2·N-3·N-4). 순수 함수.
 * 앱 내 알림은 항상 만든다. 여기서는 바깥 채널로 보낼지만 정한다.
 */
public final class NotificationRouting {

    public static final String MAIL = "MAIL";
    public static final String MESSENGER = "MESSENGER";
    public static final List<String> CHANNELS = List.of(MAIL, MESSENGER);

    /** 유형별 이름·기본값·잠금 (잠금 = 사용자가 끌 수 없음, 메일만) */
    public record Rule(String label, boolean mail, boolean messenger, boolean mailLocked) {}

    public static final Map<String, Rule> RULES;
    static {
        Map<String, Rule> m = new LinkedHashMap<>();
        m.put("OBLIGATION_DUE", new Rule("의무 일정 기한", true, true, true));
        m.put("PM_REVOKED", new Rule("PM 공백", true, true, true));
        m.put("ACCESS_REQUESTED", new Rule("기밀 열람 요청", true, true, false));
        m.put("ACCESS_DECIDED", new Rule("기밀 열람 승인·거절", true, false, false));
        m.put("TASK_ASSIGNED", new Rule("업무 배정", true, true, false));
        m.put("ISSUE_ASSIGNED", new Rule("이슈 배정", true, true, false));
        m.put("MENTIONED", new Rule("멘션", true, true, false));
        m.put("MEMBER_ADDED", new Rule("사업 참여", true, false, false));
        m.put("MEMBER_DEPT_CHANGED", new Rule("참여자 부서 이동", true, false, false));
        m.put("WEEKLY_REMINDER", new Rule("주간 업데이트 미작성", false, true, false));
        m.put("COMMENT_ADDED", new Rule("관찰 중 새 댓글", false, false, false));
        m.put("WA_TXN_CHANGED", new Rule("법인카드 결재 취소·반려", true, false, false));
        RULES = java.util.Collections.unmodifiableMap(m);
    }

    private static final int[] RETRY_MINUTES = {5, 30, 120};

    private NotificationRouting() {}

    public static boolean defaultOn(String type, String channel) {
        Rule r = RULES.get(type);
        if (r == null) return false;
        return switch (channel) {
            case MAIL -> r.mail();
            case MESSENGER -> r.messenger();
            default -> false;
        };
    }

    public static boolean locked(String type, String channel) {
        Rule r = RULES.get(type);
        return r != null && MAIL.equals(channel) && r.mailLocked();
    }

    /** @param override 사용자 설정 (없으면 null) */
    public static boolean wants(String type, String channel, Boolean override) {
        if (!RULES.containsKey(type) || !CHANNELS.contains(channel)) return false;
        if (locked(type, channel)) return true;
        return override != null ? override : defaultOn(type, channel);
    }

    public record Recipient(Long userId, String username, String email, boolean active) {}

    public record PrefKey(Long userId, String channel) {}

    public record Target(Recipient recipient, String channel, String address) {}

    /**
     * 보낼 대상. 켜진 채널 × 받는 사람 중 원하는 것만. 재직 중이 아니거나 주소가 없으면 뺀다.
     * 메일 주소 = e-HR 메일, 메신저 ID = 로그인 계정 (6c에서 다르면 매핑 추가).
     */
    public static List<Target> route(String type, Collection<Recipient> recipients, Set<String> availableChannels,
                                     Map<PrefKey, Boolean> overrides) {
        List<Target> out = new ArrayList<>();
        for (Recipient r : recipients) {
            if (!r.active()) continue;
            for (String ch : CHANNELS) {
                if (!availableChannels.contains(ch)) continue;
                if (!wants(type, ch, overrides.get(new PrefKey(r.userId(), ch)))) continue;
                String address = MAIL.equals(ch) ? r.email() : r.username();
                if (address == null || address.isBlank()) continue;
                out.add(new Target(r, ch, address.strip()));
            }
        }
        return out;
    }

    public record Content(String subject, String body) {}

    /** 제목·본문. 기밀 사업은 사업명·메시지를 넣지 않는다 (결정 N-3) */
    public static Content compose(String type, String projectName, boolean secret, String message,
                                  String link, String settingsLink) {
        Rule r = RULES.get(type);
        String label = r == null ? "알림" : r.label();
        String footer = "\n\n바로 가기: " + link + "\n수신 설정 바꾸기: " + settingsLink;
        if (secret) {
            return new Content("[ProjTrack] 기밀 사업 알림이 있습니다",
                "기밀 사업에 새 알림이 있습니다. 내용은 플랫폼에서 확인하세요." + footer);
        }
        String subject = "[ProjTrack] " + label + (projectName == null ? "" : " · " + projectName);
        return new Content(subject, message + footer);
    }

    /** n번째 실패 뒤 다시 보낼 때까지 분. 더 보내지 않으면 null */
    public static Integer retryDelayMinutes(int failedAttempts) {
        if (failedAttempts < 1) throw new IllegalArgumentException("attempts >= 1");
        return failedAttempts <= RETRY_MINUTES.length ? RETRY_MINUTES[failedAttempts - 1] : null;
    }
}
