package com.example.projtrack.auth.ehr;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** 매일 e-HR 동기화 ({@code ehr.sync.enabled=true}일 때만 등록). */
@Slf4j
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "ehr.sync.enabled", havingValue = "true")
@RequiredArgsConstructor
public class EhrSyncScheduler {

    private final EhrSyncService syncService;

    @Scheduled(cron = "${ehr.sync.cron:0 0 2 * * *}", zone = "Asia/Seoul")
    public void daily() {
        var result = syncService.sync();
        log.info("e-HR 동기화 결과: runId={}, status={}, message={}", result.runId(), result.status(), result.message());
    }
}
