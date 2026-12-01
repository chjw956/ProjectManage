package com.example.projtrack.auth.ehr;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param client none | fake (실제 구현이 생기면 값 추가)
 */
@ConfigurationProperties(prefix = "ehr")
public record EhrProperties(String client, Sync sync) {

    /**
     * @param abortIfShrinkRatio  직전 성공 대비 사원 수가 이 비율 이상 줄면 중단
     * @param abortIfRevokeOver   이번 회차 신규 회수 인원 하한 기준
     * @param abortIfRevokeRatio  재직자 대비 신규 회수 비율 기준. 회수 인원이 max(over, 재직자×ratio)를 넘으면 중단
     */
    public record Sync(boolean enabled, String cron, double abortIfShrinkRatio,
                       int abortIfRevokeOver, double abortIfRevokeRatio) {}
}
