package com.example.projtrack.notify.channel;

import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.integration.IntegrationProperties;
import com.example.projtrack.notify.domain.Notification;
import com.example.projtrack.notify.domain.NotificationDelivery;
import com.example.projtrack.notify.repository.NotificationDeliveryRepository;
import com.example.projtrack.notify.repository.NotificationRepository;
import com.example.projtrack.project.repository.ProjectRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 발송 대기를 채널로 보낸다 (slice-notify.md §B, 결정 N-1).
 * <ul>
 *   <li>알림을 만든 트랜잭션이 커밋되면 바로 보낸다. 롤백되면 대기 행도 없으므로 보내지 않는다</li>
 *   <li>실패하면 5·30·120분 뒤 다시, 네 번째 실패면 FAILED. 앱 내 알림에는 영향이 없다</li>
 *   <li>한 건씩 자기 트랜잭션에서 처리해, 한 건의 실패가 다른 건을 막지 않는다</li>
 * </ul>
 * 커밋 뒤 발송은 {@code notifyExecutor}(별도 스레드)에서 한다. SMTP가 느려도 요청 응답이 늦어지지 않는다.
 */
@Slf4j
@Component
public class NotificationDispatcher {

    static final int BATCH = 200;

    private final NotificationDeliveryRepository deliveryRepo;
    private final NotificationRepository notificationRepo;
    private final ProjectRepository projectRepo;
    private final AppUserRepository userRepo;
    private final NotificationChannels channels;
    private final IntegrationProperties links;
    private final NotifyProperties props;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final TaskExecutor executor;

    public NotificationDispatcher(NotificationDeliveryRepository deliveryRepo, NotificationRepository notificationRepo,
                                  ProjectRepository projectRepo, AppUserRepository userRepo,
                                  NotificationChannels channels, IntegrationProperties links, NotifyProperties props,
                                  Clock clock, PlatformTransactionManager txManager,
                                  @Qualifier("notifyExecutor") TaskExecutor executor) {
        this.deliveryRepo = deliveryRepo;
        this.notificationRepo = notificationRepo;
        this.projectRepo = projectRepo;
        this.userRepo = userRepo;
        this.channels = channels;
        this.links = links;
        this.props = props;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.executor = executor;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onQueued(DeliveriesQueued event) {
        dispatchLater(event.deliveryIds());
    }

    /** 발송 스레드에 맡긴다. 못 맡기면(대기열 가득) 대기로 두고 재시도 배치가 보낸다 */
    public void dispatchLater(List<Long> ids) {
        try {
            executor.execute(() -> dispatch(ids));
        } catch (RuntimeException e) {
            log.warn("알림 발송을 바로 맡기지 못해 재시도 배치로 넘김: {}건 ({})", ids.size(), e.getMessage());
        }
    }

    /** 다시 보낼 때가 된 대기 건 (켜진 채널만). @return 처리한 건수 */
    public int retryDue() {
        if (channels.available().isEmpty()) return 0;
        List<Long> ids = deliveryRepo.findDueIds(OffsetDateTime.now(clock), channels.available(), PageRequest.of(0, BATCH));
        dispatch(ids);
        return ids.size();
    }

    /** 끝난(SENT·FAILED) 발송 행 정리 (결정 N-6). 알림 원본은 남는다 */
    public int cleanup() {
        OffsetDateTime before = OffsetDateTime.now(clock).minusDays(props.retention());
        Integer n = tx.execute(s -> deliveryRepo.deleteFinishedBefore(before));
        if (n != null && n > 0) log.info("알림 발송 기록 정리 {}건 ({}일 경과)", n, props.retention());
        return n == null ? 0 : n;
    }

    public void dispatch(List<Long> ids) {
        for (Long id : ids) {
            try {
                tx.executeWithoutResult(s -> deliverOne(id));
            } catch (RuntimeException e) {
                log.warn("알림 발송 처리 실패: delivery={} ({})", id, e.getMessage());
            }
        }
    }

    private void deliverOne(Long id) {
        NotificationDelivery d = deliveryRepo.findById(id).orElse(null);
        if (d == null || !"PENDING".equals(d.getStatus())) return;
        NotificationChannel channel = channels.get(d.getChannel());
        if (channel == null) return;   // 채널이 꺼졌으면 대기로 둔다 (켜지면 재시도 배치가 보낸다)

        Notification n = notificationRepo.findById(d.getNotificationId()).orElse(null);
        if (n == null) return;
        String username = userRepo.findById(d.getRecipientId()).map(u -> u.getUsername()).orElse("?");
        var content = content(n);
        OffsetDateTime now = OffsetDateTime.now(clock);
        d.setAttempts(d.getAttempts() + 1);
        try {
            channel.deliver(new NotificationChannel.OutgoingMessage(d.getDeliveryId(), d.getAddress(), username,
                n.getType(), content.subject(), content.body()));
            d.setStatus("SENT");
            d.setSentAt(now);
            d.setNextAttemptAt(null);
            d.setLastError(null);
        } catch (Exception e) {
            String error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            d.setLastError(error.length() > 500 ? error.substring(0, 500) : error);
            Integer delay = NotificationRouting.retryDelayMinutes(d.getAttempts());
            if (delay == null) {
                d.setStatus("FAILED");
                d.setNextAttemptAt(null);
                log.warn("알림 발송 실패(포기): channel={}, delivery={}, to={}, type={}, attempts={} ({})",
                    d.getChannel(), d.getDeliveryId(), username, n.getType(), d.getAttempts(), d.getLastError());
            } else {
                d.setNextAttemptAt(now.plusMinutes(delay));
                log.warn("알림 발송 실패({}분 뒤 다시): channel={}, delivery={}, to={}, type={} ({})",
                    delay, d.getChannel(), d.getDeliveryId(), username, n.getType(), d.getLastError());
            }
        }
    }

    private NotificationRouting.Content content(Notification n) {
        String base = links.webBaseUrl() == null ? "" : links.webBaseUrl().replaceAll("/+$", "");
        String projectName = null;
        boolean secret = false;
        String link = base + "/my";
        if (n.getProjectId() != null) {
            var p = projectRepo.findById(n.getProjectId()).orElse(null);
            if (p != null) {
                projectName = p.getName();
                secret = "SECRET".equals(p.getSecurityLevel());
            }
            link = base + "/projects/" + n.getProjectId() + "/home";
        }
        return NotificationRouting.compose(n.getType(), projectName, secret, n.getMessage(), link,
            base + "/my/notifications");
    }
}
