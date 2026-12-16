package com.example.projtrack.docqa.interpret;

import java.text.Normalizer;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 증적 챗봇 질문 해석 (slice-evidence-qa.md §C). 순수 함수, DB 없음.
 *
 * <pre>질문 → 정규화 → 동의어 치환 → 대상 찾기 → 시기 → 의도 찾기</pre>
 *
 * <ul>
 *   <li>대상: 사업의 이름 사전(증빙 유형 이름·별칭, 집행 항목, 의무 일정, 비목)이 띄어쓰기를 뺀 질문에 들어 있는지 본다.
 *       겹치면 긴 이름. 이름 전체가 없으면 질문 단어가 이름 일부인 항목을 후보로 둔다({@code partial})</li>
 *   <li>의도: 대상을 지운 나머지 글자에서 단서 단어를 찾는다. 판정 순서는 {@link #decide}</li>
 * </ul>
 */
public final class QuestionInterpreter {

    public static final String HELP = "HELP";
    public static final String EVIDENCE_MISSING = "EVIDENCE_MISSING";
    public static final String EVIDENCE_FIND = "EVIDENCE_FIND";
    public static final String EVIDENCE_UNCONFIRMED = "EVIDENCE_UNCONFIRMED";
    public static final String OBLIGATION_NEXT = "OBLIGATION_NEXT";
    public static final String BUDGET_LINE_STATUS = "BUDGET_LINE_STATUS";
    public static final String PAYMENT_STATUS = "PAYMENT_STATUS";
    public static final String FILE_SEARCH = "FILE_SEARCH";

    /** 규칙 응답 의도 (FILE_SEARCH 제외) */
    public static final Set<String> RULE_INTENTS = Set.of(HELP, EVIDENCE_MISSING, EVIDENCE_FIND, EVIDENCE_UNCONFIRMED,
        OBLIGATION_NEXT, BUDGET_LINE_STATUS, PAYMENT_STATUS);
    /** 정부사업에서만 답하는 의도 */
    public static final Set<String> GOV_ONLY = Set.of(EVIDENCE_MISSING, EVIDENCE_FIND, EVIDENCE_UNCONFIRMED,
        OBLIGATION_NEXT, BUDGET_LINE_STATUS);

    /** 단서 단어 묶음 키. 설정 {@code docqa.intents.<키>}로 바꿀 수 있다 */
    public static final String K_HELP = "HELP";
    public static final String K_FILE = "FILE_SEARCH";
    public static final String K_MISSING = "EVIDENCE_MISSING";
    public static final String K_UNCONFIRMED = "EVIDENCE_UNCONFIRMED";
    public static final String K_EVIDENCE = "EVIDENCE";
    public static final String K_OBLIGATION = "OBLIGATION_NEXT";
    public static final String K_BUDGET = "BUDGET_LINE_STATUS";
    public static final String K_PAYMENT = "PAYMENT_STATUS";
    public static final String K_DELAYED = "DELAYED";
    /** 파일 위치를 묻는 말. 의도를 정하지 않고, "남은 단어"에서 빼는 데만 쓴다 */
    public static final String K_FIND = "FIND";

    /** 기본 단서 단어 (띄어쓰기 없이 비교한다) */
    public static final Map<String, List<String>> DEFAULT_KEYWORDS = Map.of(
        K_HELP, List.of("도움말", "뭘물어", "뭐물어", "무엇을물어", "사용법", "어떻게써", "뭘할수", "무엇을할수"),
        K_FILE, List.of("본문", "내용", "적힌", "적혀", "문구", "언급"),
        K_MISSING, List.of("누락", "빠진", "빠졌", "안낸", "안냈", "미제출", "제출안"),
        K_UNCONFIRMED, List.of("확인안된", "확인안됨", "확인안한", "확인대기", "미확인", "확인전", "검토대기"),
        K_EVIDENCE, List.of("증빙"),
        K_OBLIGATION, List.of("기한", "보고", "정산", "제출일", "언제까지", "의무"),
        K_BUDGET, List.of("집행률", "얼마나썼", "얼마썼", "남은예산", "잔액", "예산", "비목"),
        K_PAYMENT, List.of("집행", "지급", "입금", "송금", "지연"),
        K_DELAYED, List.of("지연", "밀린", "늦은"),
        K_FIND, List.of("어디", "파일", "위치", "찾아", "링크", "원본", "있어", "있나", "보여", "알려")
    );

    /** 집행 구분 단어 → pay_type */
    public static final Map<String, String> PAY_TYPES = Map.of("선금", "ADVANCE", "중도금", "INTERIM", "잔금", "FINAL");

    private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final Pattern MONTH = Pattern.compile("(\\d{1,2})월");
    /** 단어 끝 조사·어미 (부분 일치용으로 떼어 본다) */
    private static final int MAX_TAIL = 2;

    public enum Kind { EVIDENCE_TYPE, PAYMENT, OBLIGATION, BUDGET_LINE }

    /** 이름 사전 항목. {@code tag}: 집행 항목의 pay_type */
    public record Entry(Kind kind, long id, String name, List<String> aliases, String tag) {
        public Entry(Kind kind, long id, String name) {
            this(kind, id, name, List.of(), null);
        }
    }

    /** 기간 (포함). label 예: "이번 달", "12월" */
    public record Period(LocalDate from, LocalDate to, String label) {
        public boolean contains(LocalDate d) {
            return d != null && !d.isBefore(from) && !d.isAfter(to);
        }
    }

    /**
     * @param exact        이름 전체가 질문에 있는 대상 (종류별, 같은 이름이면 여러 개)
     * @param partial      이름 일부만 맞는 후보 (전체 일치가 없는 종류만)
     * @param payType      선금·중도금·잔금 단어
     * @param delayedOnly  "지연" 단어
     */
    public record Interpretation(String intent, Map<Kind, List<Entry>> exact, Map<Kind, List<Entry>> partial,
                                 String payType, boolean delayedOnly, Period period) {

        public List<Entry> exact(Kind k) {
            return exact.getOrDefault(k, List.of());
        }

        /** 전체 일치가 있으면 그것, 없으면 부분 후보 */
        public List<Entry> targets(Kind k) {
            List<Entry> e = exact(k);
            return e.isEmpty() ? partial.getOrDefault(k, List.of()) : e;
        }
    }

    private final Map<String, List<String>> keywords;
    private final List<String[]> synonyms;
    private final Set<String> stopwords;

    /**
     * @param keywords  단서 단어 덮어쓰기 (null·빈 묶음은 기본값)
     * @param synonyms  {@code "정산=결산"}, {@code "기한=마감,데드라인"} 형식. 오른쪽 단어를 왼쪽으로 바꾼다
     * @param stopwords 질문 꼬리말 (부분 일치 단어에서 뺀다)
     */
    public QuestionInterpreter(Map<String, List<String>> keywords, Collection<String> synonyms, Collection<String> stopwords) {
        Map<String, List<String>> k = new LinkedHashMap<>(DEFAULT_KEYWORDS);
        if (keywords != null) {
            keywords.forEach((key, v) -> {
                if (v != null && !v.isEmpty()) k.put(key.toUpperCase(Locale.ROOT), v.stream().map(QuestionInterpreter::compact).toList());
            });
        }
        this.keywords = k;
        this.synonyms = parseSynonyms(synonyms);
        this.stopwords = new HashSet<>();
        if (stopwords != null) stopwords.forEach(s -> this.stopwords.add(compact(s)));
    }

    // ---------------------------------------------------------------- 해석

    public Interpretation interpret(String question, List<Entry> dictionary, LocalDate today) {
        String norm = applySynonyms(normalize(question));
        String text = compact(norm);

        // 1. 대상: 긴 이름부터, 이미 잡은 구간 안에 들어가면 버린다 (같은 구간·같은 길이는 함께 둔다)
        List<Hit> hits = new ArrayList<>();
        for (Entry e : dictionary) {
            for (String n : names(e)) {
                int i = text.indexOf(n);
                if (n.length() >= 2 && i >= 0) hits.add(new Hit(e, i, n.length()));
            }
        }
        hits.sort(Comparator.comparingInt(Hit::len).reversed().thenComparingInt(Hit::start));
        List<Hit> kept = new ArrayList<>();
        for (Hit h : hits) {
            boolean covered = kept.stream().anyMatch(k -> k.covers(h) && !(k.start == h.start && k.len == h.len));
            boolean dup = kept.stream().anyMatch(k -> k.entry.equals(h.entry));
            if (!covered && !dup) kept.add(h);
        }
        Map<Kind, List<Entry>> exact = new LinkedHashMap<>();
        for (Hit h : kept) exact.computeIfAbsent(h.entry.kind(), x -> new ArrayList<>()).add(h.entry);

        // 증빙 유형 이름 바로 뒤가 "에서"면 그 문서에서 찾는 질문 ("회의록에서 납품일")
        boolean fromDocument = kept.stream().anyMatch(h -> h.entry.kind() == Kind.EVIDENCE_TYPE
            && text.startsWith("에서", h.start + h.len));

        // 2. 나머지 글자 (대상 자리를 구분자로)
        StringBuilder rest = new StringBuilder(text);
        for (Hit h : kept) {
            for (int i = h.start; i < h.start + h.len; i++) rest.setCharAt(i, '|');
        }
        String r = rest.toString();

        // 3. 시기
        Period period = period(r, today);

        String payType = null;
        for (var p : PAY_TYPES.entrySet()) {
            if (r.contains(p.getKey())) payType = p.getValue();
        }
        boolean delayed = has(r, K_DELAYED);

        // 4. 부분 일치 후보 (집행 항목·의무 일정·비목만, 전체 일치가 없는 종류)
        Set<String> words = partialWords(norm, kept);
        Map<Kind, List<Entry>> partial = new LinkedHashMap<>();
        for (Kind k : List.of(Kind.PAYMENT, Kind.OBLIGATION, Kind.BUDGET_LINE)) {
            if (exact.containsKey(k) || words.isEmpty()) continue;
            int best = 0;
            List<Entry> found = new ArrayList<>();
            for (Entry e : dictionary) {
                if (e.kind() != k) continue;
                String n = compact(e.name());
                int score = (int) words.stream().filter(w -> matchesWord(n, w)).count();
                if (score > best) {
                    best = score;
                    found.clear();
                }
                if (score > 0 && score == best) found.add(e);
            }
            if (!found.isEmpty()) partial.put(k, found);
        }

        // 대상·단서로 쓰이지 않은 단어 ("검수조서 납품일"의 납품일) → 증빙 유형 이름이 있어도 본문을 묻는 질문
        boolean leftover = words.stream().anyMatch(w -> dictionary.stream()
            .filter(e -> e.kind() != Kind.EVIDENCE_TYPE)
            .noneMatch(e -> matchesWord(compact(e.name()), w)));
        String intent = decide(r, exact, partial, payType, fromDocument || leftover && exact.containsKey(Kind.EVIDENCE_TYPE));
        return new Interpretation(intent, exact, partial, payType, delayed, period);
    }

    /**
     * 의도 판정 순서 (먼저 맞는 것):
     * 도움말 → 본문 찾기 단서·"문서에서"·(증빙 유형 + 남은 단어) → 누락 → 확인 대기 → 증빙 유형 → (집행·의무 일정 + "증빙") → 비목 이름 →
     * 집행 항목 이름 → 의무 일정 이름 → 기한 단서 → 예산 단서 → 집행 단서·선금 등 → 그 외 본문 찾기
     */
    private String decide(String r, Map<Kind, List<Entry>> exact, Map<Kind, List<Entry>> partial, String payType,
                          boolean fromDocument) {
        if (has(r, K_HELP)) return HELP;
        if (has(r, K_FILE) || fromDocument) return FILE_SEARCH;
        if (has(r, K_MISSING)) return EVIDENCE_MISSING;
        if (has(r, K_UNCONFIRMED)) return EVIDENCE_UNCONFIRMED;
        if (exact.containsKey(Kind.EVIDENCE_TYPE)) return EVIDENCE_FIND;
        boolean evidenceWord = has(r, K_EVIDENCE);
        boolean target = exact.containsKey(Kind.PAYMENT) || exact.containsKey(Kind.OBLIGATION)
            || partial.containsKey(Kind.PAYMENT) || partial.containsKey(Kind.OBLIGATION) || payType != null;
        if (evidenceWord && target) return EVIDENCE_FIND;
        if (exact.containsKey(Kind.BUDGET_LINE)) return BUDGET_LINE_STATUS;
        if (exact.containsKey(Kind.PAYMENT)) return PAYMENT_STATUS;
        if (exact.containsKey(Kind.OBLIGATION)) return OBLIGATION_NEXT;
        if (has(r, K_OBLIGATION)) return OBLIGATION_NEXT;
        if (has(r, K_BUDGET)) return BUDGET_LINE_STATUS;
        if (has(r, K_PAYMENT) || payType != null) return PAYMENT_STATUS;
        return FILE_SEARCH;
    }

    // ---------------------------------------------------------------- 시기

    static Period period(String r, LocalDate today) {
        if (r.contains("이번주") || r.contains("금주")) {
            LocalDate mon = today.with(DayOfWeek.MONDAY);
            return new Period(mon, mon.plusDays(6), "이번 주");
        }
        if (r.contains("다음주")) {
            LocalDate mon = today.with(DayOfWeek.MONDAY).plusWeeks(1);
            return new Period(mon, mon.plusDays(6), "다음 주");
        }
        if (r.contains("이번달") || r.contains("이달")) return month(today, "이번 달");
        if (r.contains("다음달")) return month(today.plusMonths(1), "다음 달");
        if (r.contains("지난달")) return month(today.minusMonths(1), "지난 달");
        if (r.contains("올해") || r.contains("금년")) {
            return new Period(today.withDayOfYear(1), today.withDayOfYear(today.lengthOfYear()), "올해");
        }
        Matcher m = MONTH.matcher(r);
        if (m.find()) {
            int mm = Integer.parseInt(m.group(1));
            if (mm >= 1 && mm <= 12) return month(today.withDayOfMonth(1).withMonth(mm), mm + "월");
        }
        return null;
    }

    private static Period month(LocalDate d, String label) {
        LocalDate first = d.withDayOfMonth(1);
        return new Period(first, first.plusMonths(1).minusDays(1), label);
    }

    // ---------------------------------------------------------------- 도우미

    private boolean has(String r, String key) {
        return keywords.getOrDefault(key, List.of()).stream().anyMatch(r::contains);
    }

    private Set<String> partialWords(String norm, List<Hit> kept) {
        Set<String> skip = new HashSet<>(stopwords);
        keywords.values().forEach(skip::addAll);
        skip.addAll(PAY_TYPES.keySet());
        Set<String> out = new LinkedHashSet<>();
        for (String w : NON_WORD.split(norm)) {
            if (w.length() < 2 || isSkipped(w, skip)) continue;
            if (kept.stream().anyMatch(h -> names(h.entry).stream().anyMatch(n -> n.contains(w)))) continue;
            if (MONTH.matcher(w).matches()) continue;
            out.add(w);
        }
        return out;
    }

    /** 단서 단어·꼬리말이거나, 끝 1~2글자를 떼면 그렇게 되는 단어 ("집행돼", "기한은") */
    private static boolean isSkipped(String w, Set<String> skip) {
        for (int cut = 0; cut <= MAX_TAIL && w.length() - cut >= 2; cut++) {
            if (skip.contains(w.substring(0, w.length() - cut))) return true;
        }
        return false;
    }

    /** 단어가 이름에 있는지. 끝의 조사·어미 1~2글자를 떼어서도 본다 (남는 글자는 2글자 이상) */
    static boolean matchesWord(String name, String word) {
        for (int cut = 0; cut <= MAX_TAIL; cut++) {
            if (word.length() - cut < 2) break;
            if (name.contains(word.substring(0, word.length() - cut))) return true;
        }
        return false;
    }

    private static List<String> names(Entry e) {
        List<String> out = new ArrayList<>();
        out.add(compact(e.name()));
        if (e.aliases() != null) e.aliases().forEach(a -> out.add(compact(a)));
        return out.stream().filter(s -> !s.isEmpty()).distinct().toList();
    }

    private String applySynonyms(String s) {
        String out = s;
        for (String[] p : synonyms) out = out.replace(p[1], p[0]);
        return out;
    }

    /** "기한=마감,데드라인" → [기한, 마감], [기한, 데드라인]. 긴 변형부터 바꾼다 */
    static List<String[]> parseSynonyms(Collection<String> lines) {
        List<String[]> out = new ArrayList<>();
        if (lines == null) return out;
        for (String line : lines) {
            int eq = line == null ? -1 : line.indexOf('=');
            if (eq <= 0) continue;
            String canonical = normalize(line.substring(0, eq)).strip();
            for (String v : line.substring(eq + 1).split(",")) {
                String variant = normalize(v).strip();
                if (!variant.isEmpty() && !canonical.isEmpty() && !variant.equals(canonical)) {
                    out.add(new String[]{canonical, variant});
                }
            }
        }
        out.sort(Comparator.comparingInt((String[] p) -> p[1].length()).reversed());
        return out;
    }

    static String normalize(String s) {
        return Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }

    static String compact(String s) {
        return SPACES.matcher(normalize(s)).replaceAll("");
    }

    private record Hit(Entry entry, int start, int len) {
        boolean covers(Hit o) {
            return start <= o.start && o.start + o.len <= start + len;
        }
    }
}
