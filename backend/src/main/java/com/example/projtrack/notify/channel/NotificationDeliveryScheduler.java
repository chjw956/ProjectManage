package com.example.projtrack.notify.channel;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** 5분마다 재시도, 매일 03:30 발송 기록 정리 ({@code notify.dispatch.enabled=false}면 끔) */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "notify.dispatch.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class NotificationDeliveryScheduler {

    private final NotificationDispatcher dispatcher;

    @Scheduled(cron = "${notify.dispatch.retry-cron:0 */5 * * * *}", zone = "Asia/Seoul")
    public void retry() {
        dispatcher.retryDue();
    }

    @Scheduled(cron = "${notify.dispatch.cleanup-cron:0 30 3 * * *}", zone = "Asia/Seoul")
    public void cleanup() {
        dispatcher.cleanup();
    }
}
