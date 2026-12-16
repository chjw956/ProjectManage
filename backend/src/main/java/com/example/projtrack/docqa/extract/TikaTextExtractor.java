package com.example.projtrack.docqa.extract;

import com.example.projtrack.docqa.text.TextSection;
import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.Parser;
import org.apache.tika.sax.BodyContentHandler;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * Apache Tika(필요한 파서 모듈만, 결정 R-1)로 읽는 형식: DOCX·DOC·PPT, 텍스트(TXT·CSV·MD, 인코딩 자동 판별).
 * 위치 정보가 없는 형식이라 구역 하나. 파일 안에 묶인 다른 파일(첨부 개체)은 읽지 않는다.
 */
public class TikaTextExtractor implements DocumentExtractor {

    private final Parser parser = new AutoDetectParser();

    @Override
    public Set<String> extensions() {
        return Set.of("docx", "doc", "ppt", "txt", "csv", "md");
    }

    @Override
    public List<TextSection> extract(Path file) throws Exception {
        BodyContentHandler handler = new BodyContentHandler(-1);
        ParseContext context = new ParseContext();
        context.set(Parser.class, new EmptyParser());   // 묶인 개체는 건너뛴다
        try (TikaInputStream in = TikaInputStream.get(file)) {
            parser.parse(in, handler, new Metadata(), context);
        }
        return List.of(new TextSection(null, handler.toString()));
    }

    /** 첨부 개체를 읽지 않는 파서 (Tika의 EmptyParser와 같은 역할, 모듈 의존 없이) */
    private static final class EmptyParser implements Parser {
        @Override
        public Set<org.apache.tika.mime.MediaType> getSupportedTypes(ParseContext context) {
            return Set.of();
        }

        @Override
        public void parse(TikaInputStream stream, org.xml.sax.ContentHandler handler, Metadata metadata, ParseContext context) {
            // 아무것도 하지 않는다
        }
    }
}
