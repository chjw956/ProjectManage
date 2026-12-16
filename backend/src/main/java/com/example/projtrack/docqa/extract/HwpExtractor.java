package com.example.projtrack.docqa.extract;

import com.example.projtrack.docqa.text.TextSection;
import kr.dogfoot.hwplib.object.HWPFile;
import kr.dogfoot.hwplib.reader.HWPReader;
import kr.dogfoot.hwplib.tool.textextractor.TextExtractMethod;
import kr.dogfoot.hwplib.tool.textextractor.TextExtractor;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/** HWP 5.0 (hwplib, Apache-2.0). 표 안 글자도 문단 사이에 넣는다. 쪽 정보는 없어 위치 없음 */
public class HwpExtractor implements DocumentExtractor {

    @Override
    public Set<String> extensions() {
        return Set.of("hwp");
    }

    @Override
    public List<TextSection> extract(Path file) throws Exception {
        HWPFile hwp = HWPReader.fromFile(file.toFile());
        if (hwp == null) throw new IllegalStateException("HWP 파일을 읽지 못했습니다");
        return List.of(new TextSection(null, TextExtractor.extract(hwp, TextExtractMethod.InsertControlTextBetweenParagraphText)));
    }
}
