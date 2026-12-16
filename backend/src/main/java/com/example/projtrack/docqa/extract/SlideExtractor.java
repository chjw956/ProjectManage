package com.example.projtrack.docqa.extract;

import com.example.projtrack.docqa.text.TextSection;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFGroupShape;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTable;
import org.apache.poi.xslf.usermodel.XSLFTableCell;
import org.apache.poi.xslf.usermodel.XSLFTableRow;
import org.apache.poi.xslf.usermodel.XSLFTextShape;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** PPTX → 슬라이드별 구역 {@code 슬라이드 2}. 글상자·표·그룹 안의 글자를 읽는다 */
public class SlideExtractor implements DocumentExtractor {

    @Override
    public Set<String> extensions() {
        return Set.of("pptx");
    }

    @Override
    public List<TextSection> extract(Path file) throws Exception {
        List<TextSection> out = new ArrayList<>();
        try (InputStream in = Files.newInputStream(file); XMLSlideShow show = new XMLSlideShow(in)) {
            int n = 0;
            for (XSLFSlide slide : show.getSlides()) {
                n++;
                StringBuilder sb = new StringBuilder();
                for (XSLFShape shape : slide.getShapes()) append(shape, sb);
                out.add(new TextSection("슬라이드 " + n, sb.toString()));
            }
        }
        return out;
    }

    private static void append(XSLFShape shape, StringBuilder sb) {
        if (shape instanceof XSLFTextShape t) {
            sb.append(t.getText()).append("\n\n");
        } else if (shape instanceof XSLFTable table) {
            for (XSLFTableRow row : table.getRows()) {
                List<String> cells = new ArrayList<>();
                for (XSLFTableCell cell : row.getCells()) cells.add(cell.getText().strip());
                sb.append(String.join(" | ", cells)).append('\n');
            }
            sb.append('\n');
        } else if (shape instanceof XSLFGroupShape group) {
            for (XSLFShape s : group.getShapes()) append(s, sb);
        }
    }
}
