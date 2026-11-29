package com.example.projtrack.nas;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * OnlyOffice 편집 세션 키(document.key) 관리.
 *
 * <p>OnlyOffice는 document.key로 편집 세션과 캐시를 구분한다. 같은 키로 열면 문서 서버의 캐시가 뜨므로,
 * 파일 내용이 바뀌었으면 반드시 새 키를 줘야 하고, 편집 중에는 키를 유지해야 한다.</p>
 * <ul>
 *   <li><b>편집 세션</b>: 편집으로 연 뒤에는 저장(강제 저장 포함)으로 파일이 바뀌어도 키를 유지한다.
 *       같은 파일을 여는 사람(읽기 포함)은 같은 키를 받는다 (공동 편집). 최종 저장(status 2)·변경 없이 닫힘(status 4)
 *       콜백이 오면 폐기한다</li>
 *   <li><b>읽기 전용 세션</b>: 읽기 모드는 OnlyOffice가 닫힘 콜백을 보내지 않으므로, 키를 파일 상태(수정 시각·크기)에
 *       묶는다. NAS에서 파일이 직접 바뀌면 다음에 열 때 새 키를 받아 최신 내용을 본다</li>
 *   <li>콜백은 그 파일의 현재 세션 키일 때만 받는다</li>
 * </ul>
 * <p>메모리에만 보관한다. 편집 중 백엔드가 재시작되면 그 세션의 저장 콜백은 거부된다 (파일 키 레지스트리와 같은 제약).</p>
 */
@Component
public class DocumentSessions {

    private record Session(String key, FileTime modified, long size, boolean editing) {}

    private final ConcurrentHashMap<Path, Session> active = new ConcurrentHashMap<>();

    /** 읽기 전용으로 여는 경우의 세션 키 */
    public String keyFor(Path path) {
        return keyFor(path, false);
    }

    /**
     * 파일의 현재 세션 키 (OnlyOffice 키 허용 문자: 0-9 a-z, 128자 이하).
     *
     * @param editing 편집 모드로 여는지 여부. true면 이후 파일이 바뀌어도 세션이 닫힐 때까지 키를 유지한다
     */
    public String keyFor(Path path, boolean editing) {
        Path p = norm(path);
        FileTime modified = modified(p);
        long size = size(p);
        return active.compute(p, (k, cur) -> {
            boolean reuse = cur != null
                && (cur.editing() || (cur.modified().equals(modified) && cur.size() == size));
            if (reuse) {
                return editing && !cur.editing() ? new Session(cur.key(), cur.modified(), cur.size(), true) : cur;
            }
            return new Session(UUID.randomUUID().toString().replace("-", ""), modified, size, editing);
        }).key();
    }

    public boolean isActive(Path path, String docKey) {
        Session s = active.get(norm(path));
        return docKey != null && s != null && docKey.equals(s.key());
    }

    /** 세션 종료. 다른 세션 키로는 지우지 않는다. */
    public void close(Path path, String docKey) {
        active.computeIfPresent(norm(path), (k, s) -> s.key().equals(docKey) ? null : s);
    }

    private static FileTime modified(Path p) {
        try {
            return Files.getLastModifiedTime(p);
        } catch (IOException e) {
            return FileTime.fromMillis(-1);    // 읽을 수 없으면 매번 다른 상태로 본다 → 새 키
        }
    }

    private static long size(Path p) {
        try {
            return Files.size(p);
        } catch (IOException e) {
            return -1;
        }
    }

    private static Path norm(Path p) {
        return p.toAbsolutePath().normalize();
    }
}
