package com.example.projtrack.notify;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.notify.domain.Notification;
import com.example.projtrack.notify.dto.NotificationResponse;
import com.example.projtrack.notify.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.NoSuchElementException;

/** 앱 내 알림. 메일·메신저 발송은 notify 슬라이스에서 추가한다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NotificationService {

    private final NotificationRepository repo;
    private final ProjectAccessChecker accessChecker;
    private final Clock clock;

    /** 시스템이 알림을 만든다 (배치용, 권한 검사 없음). 같은 사람에게 중복 발송하지 않는다. */
    @Transactional
    public void send(Collection<Long> recipientIds, Long projectId, String type, String message) {
        for (Long id : new LinkedHashSet<>(recipientIds)) {
            Notification n = new Notification();
            n.setRecipientId(id);
            n.setProjectId(projectId);
            n.setType(type);
            n.setMessage(message);
            repo.save(n);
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
