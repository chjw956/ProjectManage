package com.example.projtrack.wa;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.Map;
import java.util.Set;

/** WA 연동 설정 검사. 모르는 client 값이나 아직 없는 실제 연결(http)이면 시작하지 않는다 (e-HR·알림 채널과 같은 방식). */
@Configuration
@EnableConfigurationProperties(WaProperties.class)
public class WaConfig {

    static final Set<String> STATUSES = Set.of("PENDING", "APPROVED", "REJECTED", "CANCELED");

    public WaConfig(WaProperties props) {
        String c = props.client() == null ? "none" : props.client();
        switch (c) {
            case "none", "fake" -> { }
            case "http" -> throw new IllegalStateException(
                "wa.client=http는 아직 없습니다. WA API 명세서를 받은 뒤 구현합니다 (slice-wa.md WA-d). none 또는 fake를 쓰세요.");
            default -> throw new IllegalStateException("wa.client는 none | fake 중 하나여야 합니다: " + c);
        }
        statusMap(props); // 형식 오류면 시작 거부
        String url = props.draftUrl();
        if (url != null && !url.matches("(?i)https?://\\S+")) {
            throw new IllegalStateException("wa.draft.url은 http:// 또는 https:// 주소여야 합니다.");
        }
    }

    /** {@code "코드=상태"} 목록 → 맵. 상태 값이 틀리면 시작 거부 */
    public static Map<String, String> statusMap(WaProperties props) {
        Map<String, String> m = new java.util.HashMap<>();
        if (props.statusMapping() == null) return m;
        for (String line : props.statusMapping()) {
            int eq = line.lastIndexOf('=');
            if (eq <= 0) throw new IllegalStateException("wa.status-mapping 형식은 \"코드=상태\"입니다: " + line);
            String status = line.substring(eq + 1).strip();
            if (!STATUSES.contains(status)) {
                throw new IllegalStateException("wa.status-mapping 상태는 " + STATUSES + " 중 하나입니다: " + line);
            }
            m.put(line.substring(0, eq).strip(), status);
        }
        return m;
    }
}
