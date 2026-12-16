package com.example.projtrack.docqa.search;

import com.example.projtrack.docqa.text.KoreanBigramTokenizer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 본문 검색의 순수 규칙 (slice-evidence-qa.md §B 순위). DB 없음.
 *
 * <ol>
 *   <li>질문 → 단어(꼬리말 `docqa.stopwords`·기호·1글자 한글 제외) → 2글자 토큰 (색인과 같은 규칙)</li>
 *   <li>점수 = DB 순위(`ts_rank_cd`) + 단어가 그대로 들어 있으면 단어마다 1점(띄어쓰기 무시) + 파일명에 있으면 0.5점</li>
 *   <li>상위 n개, 한 파일에서 최대 k개</li>
 *   <li>일치 위치: 단어를 대소문자 무시로 찾고, 본문에 없는 단어는 토큰으로 찾는다</li>
 * </ol>
 */
public final class PassageRanker {

    static final double EXACT_BONUS = 1.0;
    static final double FILE_NAME_BONUS = 0.5;

    private PassageRanker() {}

    /** 해석한 질문. {@code terms}는 정규화한 단어, {@code tokens}는 검색 토큰(중복 없음) */
    public record Query(List<String> terms, List<String> tokens) {
        public boolean isEmpty() {
            return tokens.isEmpty();
        }
    }

    public record Candidate(long chunkId, long fileId, String fileName, String locator, String content, double rank) {}

    public record Match(int start, int length) {}

    public static Query parse(String question, List<String> stopwords) {
        Set<String> stop = new LinkedHashSet<>();
        for (String s : stopwords) stop.add(KoreanBigramTokenizer.normalize(s).strip());
        Set<String> terms = new LinkedHashSet<>();
        for (String w : KoreanBigramTokenizer.normalize(question).split("[^\\p{L}\\p{N}]+")) {
            if (w.isEmpty() || stop.contains(w)) continue;
            if (KoreanBigramTokenizer.tokenize(w).isEmpty()) continue;   // 1글자 한글 등
            terms.add(w);
        }
        Set<String> tokens = new LinkedHashSet<>();
        for (String t : terms) tokens.addAll(KoreanBigramTokenizer.tokenize(t));
        return new Query(List.copyOf(terms), List.copyOf(tokens));
    }

    public static double score(Query q, Candidate c) {
        String body = squash(c.content());
        String name = squash(c.fileName());
        double s = c.rank();
        for (String t : q.terms()) {
            if (body.contains(t)) s += EXACT_BONUS;
            if (name.contains(t)) s += FILE_NAME_BONUS;
        }
        return s;
    }

    public static List<Candidate> select(Query q, List<Candidate> candidates, int limit, int perFile) {
        Map<Long, Double> scores = new HashMap<>();
        for (Candidate c : candidates) scores.put(c.chunkId(), score(q, c));
        List<Candidate> sorted = new ArrayList<>(candidates);
        sorted.sort(Comparator.comparingDouble((Candidate c) -> -scores.get(c.chunkId())).thenComparingLong(Candidate::chunkId));
        Map<Long, Integer> perFileCount = new HashMap<>();
        List<Candidate> out = new ArrayList<>();
        for (Candidate c : sorted) {
            if (out.size() >= limit) break;
            int n = perFileCount.merge(c.fileId(), 1, Integer::sum);
            if (n <= perFile) out.add(c);
        }
        return out;
    }

    /** 강조할 위치 (원문 기준, 겹치면 합침, 시작 순) */
    public static List<Match> matches(Query q, String content) {
        String lower = content.toLowerCase(Locale.ROOT);
        List<int[]> ranges = new ArrayList<>();
        for (String t : q.terms()) {
            if (!find(lower, t, ranges)) {
                for (String tok : KoreanBigramTokenizer.tokenize(t)) find(lower, tok, ranges);
            }
        }
        ranges.sort(Comparator.comparingInt(r -> r[0]));
        List<Match> out = new ArrayList<>();
        int s = -1, e = -1;
        for (int[] r : ranges) {
            if (s >= 0 && r[0] <= e) {
                e = Math.max(e, r[1]);
            } else {
                if (s >= 0) out.add(new Match(s, e - s));
                s = r[0];
                e = r[1];
            }
        }
        if (s >= 0) out.add(new Match(s, e - s));
        return out;
    }

    private static boolean find(String lower, String needle, List<int[]> ranges) {
        boolean any = false;
        int from = 0;
        while (true) {
            int i = lower.indexOf(needle, from);
            if (i < 0) return any;
            ranges.add(new int[] {i, i + needle.length()});
            any = true;
            from = i + needle.length();
        }
    }

    private static String squash(String s) {
        return s == null ? "" : KoreanBigramTokenizer.normalize(s).replaceAll("\\s+", "");
    }
}
