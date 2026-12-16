package com.example.projtrack.wa.sync;

import com.example.projtrack.wa.WaProperties;
import com.example.projtrack.wa.client.WaClientException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** 매일 WA 카드 사용 내역 수집 ({@code wa.sync.enabled=true}이고 연동이 켜져 있을 때). 기본 05:00 */
@Slf4j
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "wa.sync.enabled", havingValue = "true")
@RequiredArgsConstructor
public class WaSyncScheduler {

    private final WaSyncService sync;
    private final WaProperties props;

    @Scheduled(cron = "${wa.sync.cron:0 0 5 * * *}", zone = "Asia/Seoul")
    public void run() {
        if (!props.enabled()) return;
        log.info("WA 수집 배치 시작");
        try {
            var r = sync.syncAll();
            log.info("WA 수집 배치 끝: 카드 {}개, 받음 {}건, 새로 {}건, 바뀜 {}건, 소지자 다름 {}건, 상태 모름 {}건",
                r.cards(), r.fetched(), r.created(), r.updated(), r.skippedHolder(), r.unknownStatus());
        } catch (WaClientException e) {
            log.warn("WA 수집 배치 실패: {}", e.getMessage());
        }
    }
}
