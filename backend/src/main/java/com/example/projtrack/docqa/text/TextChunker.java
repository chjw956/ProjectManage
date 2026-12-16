package com.example.projtrack.docqa.text;

import java.util.ArrayList;
import java.util.List;

/**
 * 본문 → 문단 (slice-evidence-qa.md §A). 화면에 그대로 보여 줄 수 있게 최대 500자.
 *
 * <ul>
 *   <li>구역(페이지·시트·슬라이드)을 넘어 합치지 않는다 — 문단마다 위치가 하나</li>
 *   <li>빈 줄로 나뉜 문단 경계를 먼저 쓰고, 문단이 500자를 넘으면 문장 끝 → 줄바꿈·공백 → 500자 순으로 자른다</li>
 *   <li>버퍼가 {@link #SOFT_CHARS}자를 넘었으면 새 문단은 다음 문단으로 보낸다 (문단을 쪼개기보다 경계에서 끊는다)</li>
 * </ul>
 */
public final class TextChunker {

    public static final int MAX_CHARS = 500;
    static final int SOFT_CHARS = 350;

    private TextChunker() {}

    public static List<TextChunk> chunk(List<TextSection> sections) {
        List<TextChunk> out = new ArrayList<>();
        for (TextSection section : sections) {
            String text = clean(section.text());
            if (text.isBlank()) continue;
            StringBuilder buf = new StringBuilder();
            for (String para : text.split("\\n\\s*\\n")) {
                String p = para.strip();
                if (p.isEmpty()) continue;
                if (!buf.isEmpty() && (buf.length() + 2 + p.length() > MAX_CHARS || buf.length() >= SOFT_CHARS)) {
                    flush(out, section.locator(), buf);
                }
                if (p.length() > MAX_CHARS) {
                    flush(out, section.locator(), buf);
                    for (String piece : split(p)) {
                        out.add(new TextChunk(out.size(), section.locator(), piece));
                    }
                    continue;
                }
                if (!buf.isEmpty()) buf.append("\n\n");
                buf.append(p);
            }
            flush(out, section.locator(), buf);
        }
        return out;
    }

    private static void flush(List<TextChunk> out, String locator, StringBuilder buf) {
        if (!buf.isEmpty()) {
            out.add(new TextChunk(out.size(), locator, buf.toString()));
            buf.setLength(0);
        }
    }

    /** 500자를 넘는 한 문단을 자른다: 문장 끝 → 줄바꿈 → 공백 → 500자 */
    static List<String> split(String p) {
        List<String> pieces = new ArrayList<>();
        String rest = p;
        while (rest.length() > MAX_CHARS) {
            int cut = lastBoundary(rest);
            pieces.add(rest.substring(0, cut).strip());
            rest = rest.substring(cut).strip();
        }
        if (!rest.isEmpty()) pieces.add(rest);
        return pieces;
    }

    private static int lastBoundary(String s) {
        String window = s.substring(0, MAX_CHARS);
        int min = MAX_CHARS / 2;
        for (String end : new String[] {". ", "? ", "! ", "。", "\n"}) {
            int i = window.lastIndexOf(end);
            if (i >= min) return i + end.length();
        }
        int space = window.lastIndexOf(' ');
        if (space >= min) return space + 1;
        return MAX_CHARS;
    }

    /** 제어 문자(NUL 등) 제거, 줄 끝 공백 제거, 줄바꿈 통일, 빈 줄 3개 이상 → 2개 */
    static String clean(String text) {
        if (text == null) return "";
        String s = text.replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\n' || c == '\t' || !Character.isISOControl(c)) sb.append(c);
        }
        return sb.toString()
            .replaceAll("[ \\t\\u00A0]+\\n", "\n")
            .replaceAll("\\n{3,}", "\n\n")
            .strip();
    }
}
