package com.example.projtrack.docqa.extract;

import com.example.projtrack.docqa.text.TextSection;
import org.xml.sax.Attributes;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.XMLConstants;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * HWPX (OWPML, ZIP + XML). 의존성 없이 {@code Contents/section*.xml}의 글자({@code <hp:t>})를 읽는다.
 * 문단({@code <hp:p>}) 끝마다 줄을 바꾼다. 외부 엔티티·DTD는 막고, 압축 해제 크기에 상한을 둔다(ZIP 폭탄).
 */
public class HwpxExtractor implements DocumentExtractor {

    private static final Pattern SECTION = Pattern.compile("Contents/section(\\d+)\\.xml");
    /** 구역 XML 하나의 압축 해제 상한 */
    static final long MAX_SECTION_BYTES = 200L * 1024 * 1024;

    @Override
    public Set<String> extensions() {
        return Set.of("hwpx");
    }

    @Override
    public List<TextSection> extract(Path file) throws Exception {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            List<ZipEntry> sections = new ArrayList<>();
            zip.stream().filter(e -> SECTION.matcher(e.getName()).matches()).forEach(sections::add);
            sections.sort(Comparator.comparingInt(HwpxExtractor::sectionNo));
            StringBuilder sb = new StringBuilder();
            SAXParser parser = secureFactory().newSAXParser();
            for (ZipEntry e : sections) {
                try (InputStream in = new LimitedInputStream(zip.getInputStream(e), MAX_SECTION_BYTES)) {
                    parser.parse(in, new TextHandler(sb));
                }
                parser.reset();
            }
            return List.of(new TextSection(null, sb.toString()));
        }
    }

    private static int sectionNo(ZipEntry e) {
        Matcher m = SECTION.matcher(e.getName());
        return m.matches() ? Integer.parseInt(m.group(1)) : Integer.MAX_VALUE;
    }

    static SAXParserFactory secureFactory() throws Exception {
        SAXParserFactory f = SAXParserFactory.newInstance();
        f.setNamespaceAware(true);
        f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setFeature("http://xml.org/sax/features/external-general-entities", false);
        f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        return f;
    }

    /** {@code <t>} 안의 글자만 모으고, {@code <p>}가 끝나면 줄을 바꾼다 (네임스페이스 접두어와 무관하게 이름으로) */
    private static final class TextHandler extends DefaultHandler {
        private final StringBuilder sb;
        private int inText;

        TextHandler(StringBuilder sb) {
            this.sb = sb;
        }

        @Override
        public void startElement(String uri, String localName, String qName, Attributes attributes) {
            if ("t".equals(localName)) inText++;
        }

        @Override
        public void endElement(String uri, String localName, String qName) {
            if ("t".equals(localName)) inText--;
            else if ("p".equals(localName)) sb.append('\n');
        }

        @Override
        public void characters(char[] ch, int start, int length) {
            if (inText > 0) sb.append(ch, start, length);
        }
    }

    /** 상한을 넘게 읽으면 실패시킨다 */
    static final class LimitedInputStream extends FilterInputStream {
        private final long max;
        private long count;

        LimitedInputStream(InputStream in, long max) {
            super(in);
            this.max = max;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0) check(1);
            return b;
        }

        @Override
        public int read(byte[] buf, int off, int len) throws IOException {
            int n = super.read(buf, off, len);
            if (n > 0) check(n);
            return n;
        }

        private void check(long n) throws IOException {
            count += n;
            if (count > max) throw new IOException("압축 해제 크기 상한 초과");
        }
    }
}
