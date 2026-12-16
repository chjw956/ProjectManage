package com.example.projtrack.docqa.extract;

import com.example.projtrack.docqa.text.TextSection;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/** 형식별 본문 추출기 (slice-evidence-qa.md §A "본문 추출"). 본문을 로그에 남기지 않는다 */
public interface DocumentExtractor {

    /** 처리하는 확장자 (소문자, 점 없이) */
    Set<String> extensions();

    /** 구역(페이지·시트·슬라이드) 단위 본문. 위치가 없는 형식은 구역 하나에 {@code locator = null} */
    List<TextSection> extract(Path file) throws Exception;
}
