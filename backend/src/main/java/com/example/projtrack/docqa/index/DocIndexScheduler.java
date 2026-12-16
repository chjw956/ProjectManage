package com.example.projtrack.docqa.index;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** 새벽 전체 훑기 + 대기열 확인 (결정 R-3). {@code docqa.enabled=true}일 때만 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "docqa.enabled", havingValue = "true")
@RequiredArgsConstructor
public class DocIndexScheduler {

    private final DocIndexService service;

    @Scheduled(cron = "${docqa.index.cron}", zone = "Asia/Seoul")
    public void nightly() {
        service.scanAll();
        service.processQueue();
    }

    @Scheduled(fixedDelayString = "${docqa.index.poll-delay}", initialDelayString = "${docqa.index.poll-delay}")
    public void poll() {
        service.processQueue();
    }
}
