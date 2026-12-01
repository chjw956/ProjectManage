package com.example.projtrack.nas;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentSessionsTest {

    @TempDir Path dir;

    private Path file(String content) throws Exception {
        Path f = Files.writeString(dir.resolve("doc.docx"), content);
        Files.setLastModifiedTime(f, FileTime.from(Instant.parse("2026-11-01T00:00:00Z")));
        return f;
    }

    /** NAS에서 파일을 직접 바꾼 상황 */
    private static void modify(Path f, String content) throws Exception {
        Files.writeString(f, content);
        Files.setLastModifiedTime(f, FileTime.from(Instant.parse("2026-11-02T00:00:00Z")));
    }

    @Test
    @DisplayName("읽기: 파일이 그대로면 같은 키")
    void viewSameStateSameKey() throws Exception {
        var s = new DocumentSessions();
        Path f = file("a");
        assertThat(s.keyFor(f)).isEqualTo(s.keyFor(f));
    }

    @Test
    @DisplayName("읽기: NAS에서 파일이 바뀌면 새 키 (예전 캐시를 보지 않음)")
    void viewFileChangedNewKey() throws Exception {
        var s = new DocumentSessions();
        Path f = file("a");
        String before = s.keyFor(f);
        modify(f, "changed");
        assertThat(s.keyFor(f)).isNotEqualTo(before);
        assertThat(s.isActive(f, before)).isFalse();
    }

    @Test
    @DisplayName("편집: 저장으로 파일이 바뀌어도 세션이 닫힐 때까지 같은 키, 읽기로 들어와도 같은 키")
    void editingKeepsKey() throws Exception {
        var s = new DocumentSessions();
        Path f = file("a");
        String key = s.keyFor(f, true);
        modify(f, "forcesaved");
        assertThat(s.keyFor(f, true)).isEqualTo(key);
        assertThat(s.keyFor(f)).isEqualTo(key);
    }

    @Test
    @DisplayName("읽기 세션 중 편집으로 열면 같은 키를 편집 세션으로 이어 씀")
    void viewThenEdit() throws Exception {
        var s = new DocumentSessions();
        Path f = file("a");
        String key = s.keyFor(f);
        assertThat(s.keyFor(f, true)).isEqualTo(key);
        modify(f, "saved");
        assertThat(s.keyFor(f)).isEqualTo(key);
    }

    @Test
    @DisplayName("세션 종료 후에는 새 키, 다른 키로는 종료되지 않음")
    void closeRules() throws Exception {
        var s = new DocumentSessions();
        Path f = file("a");
        String key = s.keyFor(f, true);
        s.close(f, "other-key");
        assertThat(s.isActive(f, key)).isTrue();
        s.close(f, key);
        assertThat(s.isActive(f, key)).isFalse();
        assertThat(s.keyFor(f)).isNotEqualTo(key);
    }
}
