package com.example.projtrack.docqa.extract;

import com.example.projtrack.docqa.text.TextSection;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** PDF(텍스트) → 페이지별 구역 {@code p.1}. 글자가 없는 PDF(스캔)는 빈 결과 → 추출 서비스가 NO_TEXT로 본다 (Q-7) */
public class PdfExtractor implements DocumentExtractor {

    @Override
    public Set<String> extensions() {
        return Set.of("pdf");
    }

    @Override
    public List<TextSection> extract(Path file) throws Exception {
        try (PDDocument doc = Loader.loadPDF(file.toFile())) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            List<TextSection> out = new ArrayList<>();
            int pages = doc.getNumberOfPages();
            for (int i = 1; i <= pages; i++) {
                stripper.setStartPage(i);
                stripper.setEndPage(i);
                out.add(new TextSection("p." + i, stripper.getText(doc)));
            }
            return out;
        }
    }
}
