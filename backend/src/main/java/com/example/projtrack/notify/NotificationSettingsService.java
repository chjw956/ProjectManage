package com.example.projtrack.notify;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.audit.AuditRecorder;
import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.notify.channel.NotificationChannel;
import com.example.projtrack.notify.channel.NotificationChannels;
import com.example.projtrack.notify.channel.NotificationDispatcher;
import com.example.projtrack.notify.channel.NotificationRouting;
import com.example.projtrack.notify.domain.NotificationDelivery;
import com.example.projtrack.notify.domain.NotificationPreference;
import com.example.projtrack.notify.dto.NotificationSettingsDtos.*;
import com.example.projtrack.notify.repository.NotificationDeliveryRepository;
import com.example.projtrack.notify.repository.NotificationPreferenceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 내 알림 수신 설정과 관리자 채널 상태 (slice-notify.md §D·§F, 결정 N-2·N-4) */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationSettingsService {

    private final ProjectAccessChecker accessChecker;
    private final NotificationPreferenceRepository prefRepo;
    private final NotificationDeliveryRepository deliveryRepo;
    private final NotificationChannels channels;
    private final NotificationDispatcher dispatcher;
    private final AuditRecorder auditRecorder;
    private final AppUserRepository userRepo;
    private final Clock clock;

    @Transactional(readOnly = true)
    public Settings mine() {
        Long me = accessChecker.requireActiveUser().userId();
        return settingsOf(me);
    }

    /** 못 끄는 칸을 끄거나 모르는 유형·채널이면 400. 기본값과 같아지면 저장 행을 지운다 */
    @Transactional
    public Settings update(UpdateRequest req) {
        Long me = accessChecker.requireActiveUser().userId();
        for (Change c : req.items()) {
            if (!NotificationRouting.RULES.containsKey(c.type())) {
                throw new IllegalArgumentException("알 수 없는 알림 유형입니다: " + c.type());
            }
            if (!NotificationRouting.CHANNELS.contains(c.channel())) {
                throw new IllegalArgumentException("알 수 없는 채널입니다: " + c.channel());
            }
            if (NotificationRouting.locked(c.type(), c.channel()) && !c.enabled()) {
                throw new IllegalArgumentException("'" + NotificationRouting.RULES.get(c.type()).label()
                    + "' 메일은 끌 수 없습니다 (기한 누락 방지).");
            }
            var key = new NotificationPreference.Key(me, c.type(), c.channel());
            if (c.enabled() == NotificationRouting.defaultOn(c.type(), c.channel())) {
                prefRepo.findById(key).ifPresent(prefRepo::delete);
            } else {
                var pref = prefRepo.findById(key)
                    .orElseGet(() -> new NotificationPreference(me, c.type(), c.channel(), c.enabled()));
                pref.setEnabled(c.enabled());
                prefRepo.save(pref);
            }
        }
        prefRepo.flush();
        return settingsOf(me);
    }

    private Settings settingsOf(Long userId) {
        Map<String, Boolean> overrides = new HashMap<>();
        prefRepo.findByUserId(userId).forEach(p -> overrides.put(p.getType() + "/" + p.getChannel(), p.isEnabled()));
        List<SettingItem> items = NotificationRouting.RULES.entrySet().stream().map(e -> {
            String type = e.getKey();
            return new SettingItem(type, e.getValue().label(), true,
                NotificationRouting.wants(type, NotificationRouting.MAIL, overrides.get(type + "/MAIL")),
                NotificationRouting.wants(type, NotificationRouting.MESSENGER, overrides.get(type + "/MESSENGER")),
                NotificationRouting.locked(type, NotificationRouting.MAIL),
                NotificationRouting.locked(type, NotificationRouting.MESSENGER));
        }).toList();
        List<ChannelInfo> chs = NotificationRouting.CHANNELS.stream()
            .map(ch -> new ChannelInfo(ch, channels.available().contains(ch))).toList();
        return new Settings(chs, items);
    }

    /** 관리자 콘솔: 채널별 모드·대기·실패·24시간 발송 수 (받는 사람·본문 없음) */
    @Transactional(readOnly = true)
    public List<ChannelStatus> channelStatus() {
        accessChecker.checkAdmin();
        OffsetDateTime since = OffsetDateTime.now(clock).minusHours(24);
        return NotificationRouting.CHANNELS.stream().map(ch -> {
            NotificationDelivery lastFail = deliveryRepo.findFirstByChannelAndStatusOrderByUpdatedAtDesc(ch, "FAILED");
            return new ChannelStatus(ch, channels.mode(ch),
                deliveryRepo.countByChannelAndStatus(ch, "PENDING"),
                deliveryRepo.countByChannelAndStatus(ch, "FAILED"),
                deliveryRepo.countByChannelAndStatusAndUpdatedAtAfter(ch, "SENT", since),
                deliveryRepo.countByChannelAndStatusAndUpdatedAtAfter(ch, "FAILED", since),
                lastFail == null ? null : lastFail.getLastError(),
                lastFail == null ? null : lastFail.getUpdatedAt());
        }).toList();
    }

    /** 실패한 발송을 다시 대기로 돌리고 바로 보낸다. 감사 로그 NOTIFY_RETRY */
    @Transactional
    public RetryResult retryFailed(String channel) {
        var admin = accessChecker.checkAdmin();
        if (!NotificationRouting.CHANNELS.contains(channel)) {
            throw new IllegalArgumentException("알 수 없는 채널입니다: " + channel);
        }
        if (!channels.available().contains(channel)) {
            throw new IllegalArgumentException("꺼진 채널입니다: " + channel);
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        List<NotificationDelivery> failed = deliveryRepo.findByChannelAndStatus(channel, "FAILED");
        failed.forEach(d -> {
            d.setStatus("PENDING");
            d.setAttempts(0);
            d.setNextAttemptAt(now);
        });
        auditRecorder.event(admin.userId(), admin.username(), "NOTIFY_RETRY", null,
            Map.of("channel", channel, "count", failed.size()));
        if (!failed.isEmpty()) {
            deliveryRepo.flush();
            var ids = failed.stream().map(NotificationDelivery::getDeliveryId).toList();
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override public void afterCommit() { dispatcher.dispatchLater(ids); }
                });
        }
        return new RetryResult(failed.size());
    }

    /**
     * SMTP 설정 확인용 메일 1통을 바로 보낸다 (slice-notify.md §K). 받는 사람 허용 목록을 따른다.
     * 감사 로그 NOTIFY_TEST (주소는 남기지 않고 본인 여부·결과만).
     */
    @Transactional
    public TestMailResult testMail(TestMailRequest req) {
        var admin = accessChecker.checkAdmin();
        String mode = channels.mode(NotificationRouting.MAIL);
        NotificationChannel mail = channels.get(NotificationRouting.MAIL);
        if (mail == null) {
            throw new IllegalArgumentException("메일 채널이 꺼져 있습니다 (notify.channels.mail.mode=" + mode + ").");
        }
        String own = userRepo.findById(admin.userId()).map(u -> u.getEmail()).orElse(null);
        String to = req.to() == null || req.to().isBlank() ? own : req.to().strip();
        if (to == null || to.isBlank()) {
            throw new IllegalArgumentException("받는 주소가 없습니다. 주소를 입력하세요 (내 계정에 메일 주소가 없음).");
        }
        if (!to.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
            throw new IllegalArgumentException("메일 주소 형식이 올바르지 않습니다.");
        }
        if (!channels.accepts(NotificationRouting.MAIL, to)) {
            throw new IllegalArgumentException("받는 사람 허용 목록(notify.mail.allowed-recipients)에 없는 주소입니다.");
        }
        String error = null;
        try {
            mail.deliver(new NotificationChannel.OutgoingMessage(null, to, admin.username(), "TEST",
                "[ProjTrack] 테스트 메일",
                "ProjTrack 알림 메일 설정 확인용 테스트 메일입니다.\n이 메일을 받았다면 메일 발송 설정이 맞습니다.\n\n보낸 사람: "
                    + admin.username() + "\n보낸 시각: " + OffsetDateTime.now(clock)));
        } catch (Exception e) {
            error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            if (error.length() > 500) error = error.substring(0, 500);
            log.warn("테스트 메일 실패: mode={} ({})", mode, error);
        }
        auditRecorder.event(admin.userId(), admin.username(), "NOTIFY_TEST", null,
            Map.of("channel", NotificationRouting.MAIL, "mode", mode, "self", to.equalsIgnoreCase(own == null ? "" : own),
                "sent", error == null));
        return new TestMailResult(error == null, mode, error);
    }
}
