package com.example.projtrack.nas;

import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * UUID ↔ (사업, NAS Path) 매핑 레지스트리.
 * 브라우저 / OnlyOffice 모두 UUID 키로 파일에 접근하고, 키에 연결된 사업으로 권한을 검사한다.
 * 서버 재시작 시 초기화되므로 세션 범위의 휘발성 캐시로 사용한다.
 */
@Component
public class NasFileRegistry {

    public record Entry(Long projectId, Path path) {}

    private final ConcurrentHashMap<String, Entry> registry = new ConcurrentHashMap<>();

    /** 사업의 파일을 등록하고 UUID 키를 반환한다. */
    public String register(Long projectId, Path path) {
        String key = UUID.randomUUID().toString();
        registry.put(key, new Entry(projectId, path));
        return key;
    }

    /** UUID 키로 항목을 조회한다. 없으면 null. */
    public Entry resolve(String key) {
        return key == null ? null : registry.get(key);
    }
}
