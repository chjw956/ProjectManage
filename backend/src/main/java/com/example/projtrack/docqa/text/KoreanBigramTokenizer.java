package com.example.projtrack.docqa.text;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 한국어 검색 토큰 (slice-evidence-qa.md §B, 결정 Q-11). 형태소 분석기·DB 확장 없이 앱에서 만든다.
 *
 * <ol>
 *   <li>정규화: NFKC(전각 → 반각), 소문자</li>
 *   <li>한글 연속 구간 → 2글자씩 겹쳐 자른다 ({@code 납품일이} → 납품·품일·일이). 1글자 구간은 버린다</li>
 *   <li>영문·숫자 연속 구간 → 단어 그대로</li>
 *   <li>그 밖의 글자는 구분자</li>
 * </ol>
 * 문서와 질문에 같은 규칙을 쓴다. 규칙을 바꾸면 {@code DocIndexService.INDEXER_VERSION}을 올린다.
 */
public final class KoreanBigramTokenizer {

    /** PostgreSQL tsvector 위치 상한 */
    static final int MAX_POSITION = 16383;
    /** PostgreSQL tsvector 한 토큰의 위치 개수 상한 */
    static final int MAX_POSITIONS_PER_LEXEME = 256;

    private KoreanBigramTokenizer() {}

    public static String normalize(String text) {
        if (text == null) return "";
        return Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }

    public static List<String> tokenize(String text) {
        String s = normalize(text);
        List<String> out = new ArrayList<>();
        int i = 0;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (isHangul(c)) {
                int j = i;
                while (j < n && isHangul(s.charAt(j))) j++;
                if (j - i >= 2) {
                    for (int k = i; k + 1 < j; k++) out.add(s.substring(k, k + 2));
                }
                i = j;
            } else if (isLatinOrDigit(c)) {
                int j = i;
                while (j < n && isLatinOrDigit(s.charAt(j))) j++;
                out.add(s.substring(i, j));
                i = j;
            } else {
                i++;
            }
        }
        return out;
    }

    /**
     * 토큰 목록 → tsvector 리터럴 ({@code '검수':1,3 '조서':2}). PostgreSQL 파서를 거치지 않고 그대로 캐스팅한다.
     * 토큰은 한글·영문 소문자·숫자만이라 따옴표 이스케이프가 필요 없다.
     */
    public static String toTsvector(List<String> tokens) {
        Map<String, List<Integer>> positions = new LinkedHashMap<>();
        int pos = 0;
        for (String t : tokens) {
            pos = Math.min(pos + 1, MAX_POSITION);
            List<Integer> list = positions.computeIfAbsent(t, k -> new ArrayList<>());
            if (list.size() < MAX_POSITIONS_PER_LEXEME && (list.isEmpty() || list.getLast() != pos)) {
                list.add(pos);
            }
        }
        StringBuilder sb = new StringBuilder();
        positions.forEach((t, list) -> {
            if (!sb.isEmpty()) sb.append(' ');
            sb.append('\'').append(t).append("':");
            for (int k = 0; k < list.size(); k++) {
                if (k > 0) sb.append(',');
                sb.append(list.get(k));
            }
        });
        return sb.toString();
    }

    static boolean isHangul(char c) {
        return c >= '가' && c <= '힣';
    }

    static boolean isLatinOrDigit(char c) {
        return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
    }
}
