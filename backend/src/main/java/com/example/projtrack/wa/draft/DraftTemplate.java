package com.example.projtrack.wa.draft;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 증적 기안 HTML 템플릿 (slice-wa.md §F-3, 결정 C-11·C-33). 순수 함수: 같은 입력이면 같은 HTML.
 *
 * <ul>
 *   <li>사업 자리표시자: {@code {{사업명}}}(필수), {@code {{과제번호}}}, {@code {{기안일}}}, {@code {{합계금액}}}</li>
 *   <li>반복 구간 {@code {{#거래}} … {{/거래}}}(필수, 한 번): {@code {{비목}} {{세목}} {{거래일}} {{가맹점}} {{금액}}(필수)
 *       {{적요}} {{원결재번호}}(필수)}</li>
 *   <li>모든 값은 HTML 이스케이프한다. 템플릿 자체는 관리자가 두는 신뢰 파일이다</li>
 *   <li>모르는 자리표시자·필수 누락·반복 구간 밖의 거래 값은 {@link IllegalStateException} (서버 시작 거부)</li>
 * </ul>
 */
public final class DraftTemplate {

    static final String SECTION_OPEN = "{{#거래}}";
    static final String SECTION_CLOSE = "{{/거래}}";
    static final Set<String> DOC_KEYS = Set.of("사업명", "과제번호", "기안일", "합계금액");
    static final Set<String> ROW_KEYS = Set.of("비목", "세목", "거래일", "가맹점", "금액", "적요", "원결재번호");
    private static final Pattern TOKEN = Pattern.compile("\\{\\{\\s*([^#/}][^}]*?)\\s*}}");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy.MM.dd");

    /** 기안 한 건의 값 */
    public record Doc(String projectName, String taskNo, LocalDate draftDate, List<Row> rows) {}

    /** 거래 한 건의 값 (금액은 원) */
    public record Row(String budgetLine, String subItem, LocalDate usedOn, String merchant, BigDecimal amount, String summary,
                      String waDocNo) {}

    private final String name;
    private final String head;
    private final String row;
    private final String tail;
    private final String sha12;

    private DraftTemplate(String name, String head, String row, String tail, String sha12) {
        this.name = name;
        this.head = head;
        this.row = row;
        this.tail = tail;
        this.sha12 = sha12;
    }

    /** 템플릿을 읽고 검사한다. 틀리면 {@link IllegalStateException} */
    public static DraftTemplate parse(String name, String source) {
        int open = source.indexOf(SECTION_OPEN);
        int close = source.indexOf(SECTION_CLOSE);
        if (open < 0 || close < open || source.indexOf(SECTION_OPEN, open + 1) >= 0 || source.indexOf(SECTION_CLOSE, close + 1) >= 0) {
            throw invalid(name, "반복 구간 {{#거래}} … {{/거래}}가 한 번 있어야 합니다");
        }
        String head = source.substring(0, open);
        String row = source.substring(open + SECTION_OPEN.length(), close);
        String tail = source.substring(close + SECTION_CLOSE.length());
        Set<String> outside = new java.util.HashSet<>(keys(name, head + tail, true));
        Set<String> inside = keys(name, row, false);
        for (String req : List.of("사업명")) {
            if (!outside.contains(req)) throw invalid(name, "필수 자리표시자 {{" + req + "}}가 없습니다");
        }
        for (String req : List.of("금액", "원결재번호")) {
            if (!inside.contains(req)) throw invalid(name, "반복 구간에 필수 자리표시자 {{" + req + "}}가 없습니다");
        }
        return new DraftTemplate(name, head, row, tail, sha256(source).substring(0, 12));
    }

    /** 템플릿 이름 + 원본 SHA-256 앞 12자 (기안 기록용) */
    public String label() {
        return name + ":" + sha12;
    }

    public String render(Doc d) {
        BigDecimal total = d.rows().stream().map(Row::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        StringBuilder sb = new StringBuilder(fill(head, k -> doc(k, d, total)));
        for (Row r : d.rows()) sb.append(fill(row, k -> ROW_KEYS.contains(k) ? row(k, r) : doc(k, d, total)));
        sb.append(fill(tail, k -> doc(k, d, total)));
        return sb.toString();
    }

    public static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String won(BigDecimal v) {
        return v == null ? "" : String.format("%,d원", v.setScale(0, java.math.RoundingMode.HALF_UP).longValueExact());
    }

    // ------------------------------------------------------------------

    private static String doc(String k, Doc d, BigDecimal total) {
        return switch (k) {
            case "사업명" -> d.projectName();
            case "과제번호" -> d.taskNo();
            case "기안일" -> d.draftDate() == null ? null : DATE.format(d.draftDate());
            case "합계금액" -> won(total);
            default -> throw new IllegalStateException(k);
        };
    }

    private static String row(String k, Row r) {
        return switch (k) {
            case "비목" -> r.budgetLine();
            case "세목" -> r.subItem();
            case "거래일" -> r.usedOn() == null ? null : DATE.format(r.usedOn());
            case "가맹점" -> r.merchant();
            case "금액" -> won(r.amount());
            case "적요" -> r.summary();
            case "원결재번호" -> r.waDocNo();
            default -> throw new IllegalStateException(k);
        };
    }

    private static String fill(String part, java.util.function.Function<String, String> value) {
        Matcher m = TOKEN.matcher(part);
        StringBuilder sb = new StringBuilder();
        while (m.find()) m.appendReplacement(sb, Matcher.quoteReplacement(escape(value.apply(m.group(1).strip()))));
        m.appendTail(sb);
        return sb.toString();
    }

    private static Set<String> keys(String name, String part, boolean outside) {
        Set<String> found = new java.util.HashSet<>();
        Matcher m = TOKEN.matcher(part);
        while (m.find()) {
            String k = m.group(1).strip();
            if (outside && ROW_KEYS.contains(k)) throw invalid(name, "{{" + k + "}}는 반복 구간 {{#거래}} 안에만 둘 수 있습니다");
            // 사업 값(사업명 등)은 반복 구간 안에서도 쓸 수 있다 (줄마다 같은 값)
            if (!DOC_KEYS.contains(k) && !ROW_KEYS.contains(k)) throw invalid(name, "모르는 자리표시자 {{" + k + "}}");
            found.add(k);
        }
        return found;
    }

    private static IllegalStateException invalid(String name, String msg) {
        return new IllegalStateException("WA 증적 기안 템플릿 " + name + ": " + msg);
    }

    static String escape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            switch (c) {
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '&' -> sb.append("&amp;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&#39;");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }
}
