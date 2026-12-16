package com.example.projtrack.docqa.text;

import java.util.List;
import java.util.regex.Pattern;

/**
 * 금액 민감 판정 중 순수 규칙 (slice-evidence-qa.md §D, 결정 Q-5).
 * 집행 항목 첨부(1)·예산 자료 폴더(2)는 DB 관계라 {@code DocIndexService}가 판정한다.
 *
 * <ul>
 *   <li>3. 파일명에 설정 단어(`docqa.amount-keywords`)가 들어 있으면 파일 전체가 민감 (띄어쓰기 무시)</li>
 *   <li>4. 문단 안에 금액 형식 {@code 1,000,000원}·{@code 금 3,000원}·{@code ₩}이 있으면 그 문단만 민감</li>
 * </ul>
 * 남는 위험: {@code 3억 원}, 표 칸의 숫자만 같은 표기는 걸리지 않는다. 파일럿에서 사례를 모아 형식을 늘린다.
 */
public final class AmountSensitivity {

    private static final Pattern AMOUNT = Pattern.compile(
        "\\d{1,3}(?:,\\d{3})+\\s*원"      // 1,000,000원
        + "|금\\s*[\\d,]+\\s*원"            // 금 3,000원
        + "|₩");                           // ₩

    private AmountSensitivity() {}

    public static boolean fileNameSensitive(String fileName, List<String> keywords) {
        if (fileName == null) return false;
        String name = KoreanBigramTokenizer.normalize(fileName).replaceAll("\\s+", "");
        return keywords.stream()
            .map(k -> KoreanBigramTokenizer.normalize(k).replaceAll("\\s+", ""))
            .filter(k -> !k.isEmpty())
            .anyMatch(name::contains);
    }

    public static boolean textHasAmount(String text) {
        return text != null && AMOUNT.matcher(text).find();
    }
}
