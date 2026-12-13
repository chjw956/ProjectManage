package com.example.projtrack.auth.grant;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** 매일 01:00 기밀 열람 권한 만료를 감사 로그에 남긴다 ({@code access-grant.expiry.enabled=false}면 끔) */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "access-grant.expiry.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class AccessGrantExpiryScheduler {

    private final AccessGrantExpiryService expiryService;

    @Scheduled(cron = "${access-grant.expiry.cron:0 0 1 * * *}", zone = "Asia/Seoul")
    public void daily() {
        expiryService.recordExpired();
    }
}
