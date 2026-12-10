package com.example.projtrack.auth.ehr;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * e-HR 재직상태 원본 코드 → {@link EmploymentStatus}. 순수 함수 (slice-ehr-db.md §3, 결정 E-6).
 *
 * <p>코드는 앞뒤 공백을 지우고 대소문자를 구분하지 않고 비교한다. 매핑에 없는 코드는 빈 값이다.
 * 모르는 코드를 재직·퇴사로 짐작하면 권한을 잘못 회수할 수 있어서, 호출 쪽이 회차를 멈춘다.</p>
 */
public final class StatusCodeMapper {

    private final Map<String, EmploymentStatus> byCode = new HashMap<>();

    public StatusCodeMapper(Map<String, EmploymentStatus> mapping) {
        mapping.forEach((code, status) -> {
            String key = normalize(code);
            if (key == null) throw new IllegalArgumentException("재직상태 매핑에 빈 코드가 있습니다");
            if (status == null) throw new IllegalArgumentException("재직상태 매핑 값이 없습니다: " + code);
            EmploymentStatus prev = byCode.put(key, status);
            if (prev != null && prev != status) {
                throw new IllegalArgumentException("재직상태 매핑 코드가 겹칩니다: " + code);
            }
        });
    }

    public boolean isEmpty() {
        return byCode.isEmpty();
    }

    public Optional<EmploymentStatus> map(String rawCode) {
        String key = normalize(rawCode);
        return key == null ? Optional.empty() : Optional.ofNullable(byCode.get(key));
    }

    static String normalize(String code) {
        if (code == null) return null;
        String t = code.strip();
        return t.isEmpty() ? null : t.toUpperCase(java.util.Locale.ROOT);
    }
}
