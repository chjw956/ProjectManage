package com.example.projtrack.wa;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * WA 법인카드 연동 설정 (docs/plans/slice-wa.md §I). 기본은 꺼져 있다({@code client=none}): 메뉴·API·배치가 모두 멈춘다.
 *
 * @param client           none | fake(local·테스트) | http(명세서를 받은 뒤 WA-d)
 * @param holderInResponse WA 응답에 카드 소지자(사번)가 오는지 (가정 A-2). false면 사업 안에서 같은 뒤 4자리를 한 장만 등록한다 (C-3)
 * @param sync             수집 배치
 * @param statusMapping    WA 결재 상태 코드 → PENDING·APPROVED·REJECTED·CANCELED, {@code "코드=상태"} 목록 (A-4).
 *                         한글 코드를 맵 키로 두면 바인딩에서 빠지므로 목록으로 둔다
 */
@ConfigurationProperties(prefix = "wa")
public record WaProperties(
    String client,
    boolean holderInResponse,
    Sync sync,
    List<String> statusMapping
) {

    /**
     * @param enabled      매일 수집 배치 사용 (client가 none이 아닐 때만 의미)
     * @param cron         수집 시각 (기본 05:00 — 03:30 백업, 04:00 색인 뒤)
     * @param lookbackDays 오늘부터 며칠 전 거래까지 가져오는지
     */
    public record Sync(boolean enabled, String cron, int lookbackDays) {}

    public boolean enabled() {
        return client != null && !"none".equals(client);
    }

    public int lookbackDays() {
        return sync == null || sync.lookbackDays() <= 0 ? 60 : sync.lookbackDays();
    }
}
