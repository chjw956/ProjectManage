package com.example.projtrack.weekly;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.LocalDate;

/** 매주 금요일 15:00 미작성 알림 ({@code weekly.reminder.enabled=false}면 끔) */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "weekly.reminder.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class WeeklyReminderScheduler {

    private final WeeklyReminderService reminderService;
    private final Clock clock;

    @Scheduled(cron = "${weekly.reminder.cron:0 0 15 * * FRI}", zone = "Asia/Seoul")
    public void friday() {
        reminderService.remindMissing(LocalDate.now(clock));
    }
}
