package com.example.projtrack.docqa.extract;

import com.example.projtrack.docqa.text.TextSection;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * XLSX·XLS → 시트별 구역 {@code 시트 집행내역}. 표의 머리글이 문단마다 남도록 행을 "머리글: 값, 머리글: 값"으로 펼친다
 * (slice-evidence-qa.md §A). 첫 번째로 값이 있는 행을 머리글로 본다. 수식은 계산하지 않고 저장된 값만 읽는다.
 */
public class SpreadsheetExtractor implements DocumentExtractor {

    @Override
    public Set<String> extensions() {
        return Set.of("xlsx", "xls");
    }

    @Override
    public List<TextSection> extract(Path file) throws Exception {
        DataFormatter fmt = new DataFormatter();
        List<TextSection> out = new ArrayList<>();
        try (Workbook wb = WorkbookFactory.create(file.toFile(), null, true)) {
            for (Sheet sheet : wb) {
                List<String> header = null;
                StringBuilder sb = new StringBuilder();
                for (Row row : sheet) {
                    List<String> cells = new ArrayList<>();
                    for (int c = 0; c < Math.max(row.getLastCellNum(), 0); c++) {
                        Cell cell = row.getCell(c);
                        cells.add(cell == null ? "" : fmt.formatCellValue(cell).strip());
                    }
                    if (cells.stream().allMatch(String::isEmpty)) continue;
                    if (header == null) {
                        header = cells;
                        sb.append(String.join(" | ", cells.stream().filter(s -> !s.isEmpty()).toList())).append('\n');
                        continue;
                    }
                    List<String> parts = new ArrayList<>();
                    for (int c = 0; c < cells.size(); c++) {
                        String v = cells.get(c);
                        if (v.isEmpty()) continue;
                        String h = c < header.size() ? header.get(c) : "";
                        parts.add(h.isEmpty() ? v : h + ": " + v);
                    }
                    sb.append(String.join(", ", parts)).append('\n');
                }
                out.add(new TextSection("시트 " + sheet.getSheetName(), sb.toString()));
            }
        }
        return out;
    }
}
