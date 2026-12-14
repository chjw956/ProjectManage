package com.example.projtrack.notify;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.notify.channel.DeliveriesQueued;
import com.example.projtrack.notify.channel.NotificationRouting;
import com.example.projtrack.notify.domain.Notification;
import com.example.projtrack.notify.domain.NotificationDelivery;
import com.example.projtrack.notify.dto.NotificationResponse;
import com.example.projtrack.notify.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.NoSuchElementException;

/** 앱 내 알림 + 메일·메신저 발송 대기 (slice-notify.md). 호출처는 {@link #send}만 쓴다. */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NotificationService {

    private final NotificationRepository repo;
    private final ProjectAccessChecker accessChecker;
    private final Clock clock;
    private final com.example.projtrack.notify.repository.NotificationDeliveryRepository deliveryRepo;
    private final com.example.projtrack.notify.repository.NotificationPreferenceRepository prefRepo;
    private final com.example.projtrack.auth.repository.AppUserRepository userRepo;
    private final com.example.projtrack.notify.channel.NotificationChannels channels;
    private final org.springframework.context.ApplicationEventPublisher events;

    /**
     * 시스템이 알림을 만든다 (권한 검사 없음). 같은 사람에게 중복 발송하지 않는다.
     * 켜진 바깥 채널(메일·메신저)이 있으면 받는 사람의 수신 설정대로 발송 대기를 같은 트랜잭션에 넣고,
     * 커밋 뒤 {@code NotificationDispatcher}가 보낸다 (결정 N-1).
     */
    @Transactional
    public void send(Collection<Long> recipientIds, Long projectId, String type, String message) {
        var ids = new LinkedHashSet<>(recipientIds);
        java.util.Map<Long, Notification> byRecipient = new java.util.LinkedHashMap<>();
        for (Long id : ids) {
            Notification n = new Notification();
            n.setRecipientId(id);
            n.setProjectId(projectId);
            n.setType(type);
            n.setMessage(message);
            byRecipient.put(id, repo.save(n));
        }
        enqueue(byRecipient, type);
    }

    private void enqueue(java.util.Map<Long, Notification> byRecipient, String type) {
        var available = channels.available();
        if (available.isEmpty() || byRecipient.isEmpty()) return;
        var recipients = userRepo.findAllById(byRecipient.keySet()).stream()
            .map(u -> new NotificationRouting.Recipient(u.getUserId(), u.getUsername(), u.getEmail(),
                "ACTIVE".equals(u.getEmploymentStatus())))
            .toList();
        java.util.Map<NotificationRouting.PrefKey, Boolean> overrides = new java.util.HashMap<>();
        prefRepo.findByUserIdInAndType(byRecipient.keySet(), type)
            .forEach(p -> overrides.put(new NotificationRouting.PrefKey(p.getUserId(), p.getChannel()), p.isEnabled()));

        OffsetDateTime now = OffsetDateTime.now(clock);
        List<Long> queued = new java.util.ArrayList<>();
        int skipped = 0;
        for (var t : NotificationRouting.route(type, recipients, available, overrides)) {
            if (!channels.accepts(t.channel(), t.address())) {   // 메일 받는 사람 허용 목록 밖 (개발 환경)
                skipped++;
                continue;
            }
            NotificationDelivery d = new NotificationDelivery();
            d.setNotificationId(byRecipient.get(t.recipient().userId()).getNotificationId());
            d.setChannel(t.channel());
            d.setRecipientId(t.recipient().userId());
            d.setAddress(t.address());
            d.setStatus("PENDING");
            d.setNextAttemptAt(now);
            queued.add(deliveryRepo.save(d).getDeliveryId());
        }
        if (skipped > 0) {
            log.info("알림 {}: 받는 사람 허용 목록 밖이라 바깥 채널 발송 {}건 건너뜀", type, skipped);
        }
        if (!queued.isEmpty()) {
            events.publishEvent(new DeliveriesQueued(queued));
        }
    }

    public List<NotificationResponse> listMine(boolean unreadOnly) {
        Long me = accessChecker.requireActiveUser().userId();
        var list = unreadOnly
            ? repo.findByRecipientIdAndReadAtIsNullOrderByCreatedAtDesc(me)
            : repo.findByRecipientIdOrderByCreatedAtDesc(me);
        return list.stream().map(NotificationService::toResponse).toList();
    }

    /** 읽지 않은 내 알림을 모두 읽음 처리. 처리한 건수를 돌려준다. */
    @Transactional
    public int markAllRead() {
        Long me = accessChecker.requireActiveUser().userId();
        OffsetDateTime now = OffsetDateTime.now(clock);
        var unread = repo.findByRecipientIdAndReadAtIsNullOrderByCreatedAtDesc(me);
        unread.forEach(n -> n.setReadAt(now));
        return unread.size();
    }

    /** 본인 알림만 읽음 처리. 남의 알림은 존재를 드러내지 않도록 404. */
    @Transactional
    public void markRead(Long notificationId) {
        Long me = accessChecker.requireActiveUser().userId();
        Notification n = repo.findById(notificationId)
            .filter(x -> x.getRecipientId().equals(me))
            .orElseThrow(() -> new NoSuchElementException("Notification not found: " + notificationId));
        if (n.getReadAt() == null) {
            n.setReadAt(OffsetDateTime.now(clock));
        }
    }

    private static NotificationResponse toResponse(Notification n) {
        return new NotificationResponse(n.getNotificationId(), n.getProjectId(), n.getType(),
            n.getMessage(), n.getCreatedAt(), n.getReadAt());
    }
}
