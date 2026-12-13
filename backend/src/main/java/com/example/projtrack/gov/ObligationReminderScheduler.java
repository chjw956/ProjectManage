package com.example.projtrack.gov;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.LocalDate;

/** 매일 08:00 의무 일정 마감 알림 ({@code obligation.reminder.enabled=false}면 끔) */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "obligation.reminder.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class ObligationReminderScheduler {

    private final ObligationReminderService reminderService;
    private final Clock clock;

    @Scheduled(cron = "${obligation.reminder.cron:0 0 8 * * *}", zone = "Asia/Seoul")
    public void daily() {
        reminderService.remind(LocalDate.now(clock));
    }
}
