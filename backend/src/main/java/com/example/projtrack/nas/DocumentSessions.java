package com.example.projtrack.nas;

import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * OnlyOffice 편집 세션 키(document.key) 관리.
 *
 * <p>OnlyOffice는 document.key로 편집 세션과 캐시를 구분한다. 같은 키로 다시 열면 저장 전 캐시가 뜰 수 있으므로
 * 키는 "파일 하나의 편집 세션" 단위로 쓴다.</p>
 * <ul>
 *   <li>세션이 열려 있는 동안 같은 파일을 여는 사람은 같은 키를 받는다 (공동 편집)</li>
 *   <li>최종 저장(status 2) 또는 변경 없이 닫힘(status 4) 콜백이 오면 키를 폐기한다 → 다음에 열면 새 키</li>
 *   <li>콜백은 그 파일의 현재 세션 키일 때만 받는다</li>
 * </ul>
 * <p>메모리에만 보관한다. 편집 중 백엔드가 재시작되면 그 세션의 저장 콜백은 거부된다 (파일 키 레지스트리와 같은 제약).</p>
 */
@Component
public class DocumentSessions {

    private final ConcurrentHashMap<Path, String> active = new ConcurrentHashMap<>();

    /** 파일의 현재 세션 키. 없으면 새로 만든다. (OnlyOffice 키 허용 문자: 0-9 a-z, 128자 이하) */
    public String keyFor(Path path) {
        return active.computeIfAbsent(norm(path), p -> UUID.randomUUID().toString().replace("-", ""));
    }

    public boolean isActive(Path path, String docKey) {
        return docKey != null && docKey.equals(active.get(norm(path)));
    }

    /** 세션 종료. 다른 세션 키로는 지우지 않는다. */
    public void close(Path path, String docKey) {
        active.remove(norm(path), docKey);
    }

    private static Path norm(Path p) {
        return p.toAbsolutePath().normalize();
    }
}
