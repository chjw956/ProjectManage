package com.example.projtrack.docqa.extract;

import com.example.projtrack.docqa.text.TextSection;
import kr.dogfoot.hwplib.object.HWPFile;
import kr.dogfoot.hwplib.object.bodytext.paragraph.Paragraph;
import kr.dogfoot.hwplib.tool.blankfilemaker.BlankFileMaker;
import kr.dogfoot.hwplib.writer.HWPWriter;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 형식별 본문 추출 (slice-evidence-qa.md §A). 테스트 파일은 여기서 만든다 — 바이너리 파일을 커밋하지 않는다 (결정 R-6).
 * 모든 내용은 가상이다.
 */
class TextExtractionTest {

    @TempDir Path dir;
    final TextExtraction extraction = new TextExtraction();

    private static String all(TextExtraction.Result r) {
        return r.sections().stream().map(TextSection::text).collect(Collectors.joining("\n"));
    }

    @Test
    @DisplayName("PDF: 페이지마다 구역 p.n")
    void pdf() throws Exception {
        Path f = dir.resolve("fake-inspection.pdf");
        try (PDDocument doc = new PDDocument()) {
            for (String line : List.of("Fake inspection report page one", "Delivery accepted on page two")) {
                PDPage page = new PDPage();
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    cs.newLineAtOffset(72, 700);
                    cs.showText(line);
                    cs.endText();
                }
            }
            doc.save(f.toFile());
        }
        var r = extraction.extract(f);
        assertThat(r.sections()).extracting(TextSection::locator).containsExactly("p.1", "p.2");
        assertThat(r.sections().get(0).text()).contains("inspection report page one");
        assertThat(r.sections().get(1).text()).contains("Delivery accepted");
    }

    @Test
    @DisplayName("글자가 없는 PDF(스캔 문서)는 본문 없음")
    void scannedPdf() throws Exception {
        Path f = dir.resolve("scan.pdf");
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage());
            doc.save(f.toFile());
        }
        assertThatThrownBy(() -> extraction.extract(f)).isInstanceOf(TextExtraction.NoTextException.class);
    }

    @Test
    @DisplayName("XLSX: 시트별 구역, 행은 '머리글: 값'으로 펼친다")
    void xlsx() throws Exception {
        Path f = dir.resolve("가상 집행내역.xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(f)) {
            XSSFSheet s = wb.createSheet("집행내역");
            var h = s.createRow(0);
            h.createCell(0).setCellValue("항목");
            h.createCell(1).setCellValue("집행일");
            var r1 = s.createRow(2);   // 빈 행 하나 건너뜀
            r1.createCell(0).setCellValue("가상 장비 선금");
            r1.createCell(1).setCellValue("2026-04-28");
            wb.createSheet("빈 시트");
            wb.write(out);
        }
        var r = extraction.extract(f);
        assertThat(r.sections()).extracting(TextSection::locator).containsExactly("시트 집행내역", "시트 빈 시트");
        assertThat(r.sections().getFirst().text()).contains("항목 | 집행일").contains("항목: 가상 장비 선금, 집행일: 2026-04-28");
    }

    @Test
    @DisplayName("DOCX: Tika로 본문")
    void docx() throws Exception {
        Path f = dir.resolve("가상 결과보고서.docx");
        try (XWPFDocument doc = new XWPFDocument(); OutputStream out = Files.newOutputStream(f)) {
            doc.createParagraph().createRun().setText("가상 과제 1차년도 결과보고서");
            doc.createParagraph().createRun().setText("납품일은 2026-05-10이다.");
            doc.write(out);
        }
        var r = extraction.extract(f);
        assertThat(r.sections()).hasSize(1);
        assertThat(r.sections().getFirst().locator()).isNull();
        assertThat(all(r)).contains("1차년도 결과보고서").contains("납품일은 2026-05-10");
    }

    @Test
    @DisplayName("PPTX: 슬라이드마다 구역")
    void pptx() throws Exception {
        Path f = dir.resolve("가상 착수보고.pptx");
        try (XMLSlideShow show = new XMLSlideShow(); OutputStream out = Files.newOutputStream(f)) {
            for (String t : List.of("가상 착수 보고", "추진 일정과 검수 계획")) {
                XSLFTextBox box = show.createSlide().createTextBox();
                box.setText(t);
            }
            show.write(out);
        }
        var r = extraction.extract(f);
        assertThat(r.sections()).extracting(TextSection::locator).containsExactly("슬라이드 1", "슬라이드 2");
        assertThat(r.sections().get(1).text()).contains("검수 계획");
    }

    @Test
    @DisplayName("HWPX: section XML의 글자, 문단마다 줄바꿈. 구역 순서대로")
    void hwpx() throws Exception {
        Path f = dir.resolve("가상 검수조서.hwpx");
        String ns = "xmlns:hp=\"http://www.hancom.co.kr/hwpml/2011/paragraph\" xmlns:hs=\"http://www.hancom.co.kr/hwpml/2011/section\"";
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(f))) {
            zip.putNextEntry(new ZipEntry("mimetype"));
            zip.write("application/hwp+zip".getBytes(StandardCharsets.UTF_8));
            for (int i : new int[] {1, 0}) {   // 순서를 뒤집어 넣어도 번호 순서로 읽는다
                zip.putNextEntry(new ZipEntry("Contents/section" + i + ".xml"));
                String body = "<hs:sec " + ns + "><hp:p><hp:run><hp:t>구역" + i + " 첫 문단</hp:t></hp:run></hp:p>"
                    + "<hp:p><hp:run><hp:t>검수</hp:t><hp:t>조서</hp:t></hp:run></hp:p></hs:sec>";
                zip.write(("<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + body).getBytes(StandardCharsets.UTF_8));
            }
        }
        var r = extraction.extract(f);
        assertThat(all(r)).isEqualTo("구역0 첫 문단\n검수조서\n구역1 첫 문단\n검수조서\n");
    }

    @Test
    @DisplayName("HWPX: DTD·외부 엔티티는 거부한다")
    void hwpxRejectsDoctype() throws Exception {
        Path f = dir.resolve("evil.hwpx");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(f))) {
            zip.putNextEntry(new ZipEntry("Contents/section0.xml"));
            zip.write(("<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]>"
                + "<p><t>&e;</t></p>").getBytes(StandardCharsets.UTF_8));
        }
        assertThatThrownBy(() -> extraction.extract(f)).isInstanceOf(org.xml.sax.SAXParseException.class);
    }

    @Test
    @DisplayName("HWP 5.0: hwplib로 본문")
    void hwp() throws Exception {
        Path f = dir.resolve("가상 회의록.hwp");
        HWPFile hwp = BlankFileMaker.make();
        Paragraph p = hwp.getBodyText().getSectionList().getFirst().getParagraph(0);
        if (p.getText() == null) p.createText();
        p.getText().addString("가상 사업 착수 회의록 납품 일정 협의");
        p.getHeader().setCharacterCount(p.getHeader().getCharacterCount() + "가상 사업 착수 회의록 납품 일정 협의".length());
        HWPWriter.toFile(hwp, f.toString());

        var r = extraction.extract(f);
        assertThat(all(r)).contains("가상 사업 착수 회의록 납품 일정 협의");
    }

    @Test
    @DisplayName("TXT·CSV: Tika가 인코딩을 판별한다 (CP949 포함)")
    void text() throws Exception {
        Path utf8 = dir.resolve("메모.txt");
        Files.writeString(utf8, "가상 메모: 검수 일정 확인 필요\n둘째 줄", StandardCharsets.UTF_8);
        assertThat(all(extraction.extract(utf8))).contains("검수 일정 확인 필요");

        Path cp949 = dir.resolve("목록.csv");
        Files.write(cp949, "항목,비고\n가상 납품,검수 완료 예정 가상 문장을 조금 더 길게 적는다\n가상 정산,결과 보고 대기\n"
            .getBytes("MS949"));
        assertThat(all(extraction.extract(cp949))).contains("검수 완료 예정");
    }

    @Test
    @DisplayName("지원하지 않는 형식은 supports()가 false")
    void unsupported() {
        assertThat(extraction.supports("사진.jpg")).isFalse();
        assertThat(extraction.supports("압축.zip")).isFalse();
        assertThat(extraction.supports("보고서.HWPX")).isTrue();
        assertThat(extraction.supportedExtensions())
            .contains("pdf", "docx", "doc", "xlsx", "xls", "pptx", "ppt", "hwp", "hwpx", "txt", "csv");
    }

    @Test
    @DisplayName("시간 상한을 넘으면 TimeoutException")
    void timeout() {
        DocumentExtractor slow = new DocumentExtractor() {
            public Set<String> extensions() { return Set.of("slow"); }
            public List<TextSection> extract(Path file) throws Exception {
                Thread.sleep(5000);
                return List.of();
            }
        };
        var ex = new TextExtraction(List.of(slow), Duration.ofMillis(100), 100);
        assertThatThrownBy(() -> ex.extract(dir.resolve("a.slow"))).isInstanceOf(TimeoutException.class);
    }

    @Test
    @DisplayName("글자 수 상한에서 자르고 truncated 표시. 상한 뒤 구역은 버린다")
    void charCap() throws Exception {
        DocumentExtractor fixed = new DocumentExtractor() {
            public Set<String> extensions() { return Set.of("fix"); }
            public List<TextSection> extract(Path file) {
                return List.of(new TextSection("p.1", "가".repeat(8)), new TextSection("p.2", "나".repeat(8)),
                    new TextSection("p.3", "다다"));
            }
        };
        var ex = new TextExtraction(List.of(fixed), Duration.ofSeconds(5), 10);
        var r = ex.extract(dir.resolve("a.fix"));
        assertThat(r.truncated()).isTrue();
        assertThat(r.sections()).extracting(TextSection::text).containsExactly("가".repeat(8), "나나");
    }
}
