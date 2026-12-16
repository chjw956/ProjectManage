package com.example.projtrack.docqa.extract;

import com.example.projtrack.docqa.text.TextSection;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 확장자로 추출기를 고르고 상한을 지킨다 (slice-evidence-qa.md §A): 파일당 시간(기본 60초), 본문 글자 수(기본 200만 자).
 * 글자가 하나도 없으면 {@link NoTextException} (스캔 PDF·빈 문서, Q-7).
 */
public class TextExtraction {

    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(60);
    public static final int DEFAULT_MAX_CHARS = 2_000_000;

    /** 추출 결과. {@code truncated}면 글자 수 상한에서 잘렸다 */
    public record Result(List<TextSection> sections, boolean truncated) {}

    /** 본문이 없음 (스캔 문서·빈 문서) */
    public static class NoTextException extends Exception {
        public NoTextException() {
            super("본문 없음");
        }
    }

    private final Map<String, DocumentExtractor> byExtension = new HashMap<>();
    private final Duration timeout;
    private final int maxChars;
    private final ExecutorService executor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "docqa-extract");
        t.setDaemon(true);
        return t;
    });

    public TextExtraction() {
        this(DEFAULT_TIMEOUT, DEFAULT_MAX_CHARS);
    }

    public TextExtraction(Duration timeout, int maxChars) {
        this(List.of(new PdfExtractor(), new SpreadsheetExtractor(), new SlideExtractor(),
            new HwpExtractor(), new HwpxExtractor(), new TikaTextExtractor()), timeout, maxChars);
    }

    TextExtraction(List<DocumentExtractor> extractors, Duration timeout, int maxChars) {
        for (DocumentExtractor e : extractors) {
            for (String ext : e.extensions()) byExtension.put(ext, e);
        }
        this.timeout = timeout;
        this.maxChars = maxChars;
    }

    public Set<String> supportedExtensions() {
        return byExtension.keySet();
    }

    public boolean supports(String fileName) {
        return byExtension.containsKey(extension(fileName));
    }

    public static String extension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public Result extract(Path file) throws Exception {
        DocumentExtractor extractor = byExtension.get(extension(file.getFileName().toString()));
        if (extractor == null) throw new IllegalArgumentException("지원하지 않는 형식");
        Future<List<TextSection>> f = executor.submit(() -> extractor.extract(file));
        List<TextSection> sections;
        try {
            sections = f.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            f.cancel(true);
            throw new TimeoutException("추출 시간 초과 (" + timeout.toSeconds() + "초)");
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception ex ? ex : e;
        }
        return cap(sections);
    }

    private Result cap(List<TextSection> sections) throws NoTextException {
        List<TextSection> out = new ArrayList<>();
        int used = 0;
        boolean truncated = false;
        boolean hasText = false;
        for (TextSection s : sections) {
            String text = s.text() == null ? "" : s.text();
            if (!text.isBlank()) hasText = true;
            if (used >= maxChars) {
                truncated |= !text.isBlank();
                continue;
            }
            if (used + text.length() > maxChars) {
                text = text.substring(0, maxChars - used);
                truncated = true;
            }
            used += text.length();
            out.add(new TextSection(s.locator(), text));
        }
        if (!hasText) throw new NoTextException();
        return new Result(out, truncated);
    }
}
