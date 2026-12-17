package com.example.projtrack.wa;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * WA 법인카드 연동 설정 (docs/plans/slice-wa.md §I). 기본은 꺼져 있다({@code client=none}): 메뉴·API·배치가 모두 멈춘다.
 *
 * @param client           none | fake(local·테스트) | http(명세서를 받은 뒤 WA-d)
 * @param holderInResponse WA 응답에 카드 소지자(사번)가 오는지 (가정 A-2). false면 사업 안에서 같은 뒤 4자리를 한 장만 등록한다 (C-3)
 * @param sync             수집 배치
 * @param draft            증적 기안 (WA-c1, 결정 C-26~C-33)
 * @param statusMapping    WA 결재 상태 코드 → PENDING·APPROVED·REJECTED·CANCELED, {@code "코드=상태"} 목록 (A-4).
 *                         한글 코드를 맵 키로 두면 바인딩에서 빠지므로 목록으로 둔다
 */
@ConfigurationProperties(prefix = "wa")
public record WaProperties(
    String client,
    boolean holderInResponse,
    Sync sync,
    List<String> statusMapping,
    Draft draft
) {

    /**
     * @param url         그룹웨어 기안 API 주소. 사용자 브라우저가 그룹웨어 쿠키로 부른다 (C-26). 비면 HTML 복사 방식만
     * @param originId    기안 API {@code originId} (기본 2897, C-27)
     * @param templateDir 양식 폴더 ({@code gov.html}·{@code internal.html}). 비면 jar 안 기본본 (C-33)
     */
    public record Draft(String url, String originId, String templateDir) {}

    public String draftUrl() {
        return draft == null || draft.url() == null || draft.url().isBlank() ? null : draft.url().strip();
    }

    public String draftOriginId() {
        return draft == null || draft.originId() == null || draft.originId().isBlank() ? "2897" : draft.originId().strip();
    }

    public String draftTemplateDir() {
        return draft == null || draft.templateDir() == null || draft.templateDir().isBlank() ? null : draft.templateDir().strip();
    }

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
