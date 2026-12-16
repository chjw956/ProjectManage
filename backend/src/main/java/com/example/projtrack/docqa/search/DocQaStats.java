package com.example.projtrack.docqa.search;

import com.example.projtrack.docqa.web.DocQaDtos.QuestionStats;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * 질문 통계 (결정 U-3): 서버 메모리 카운터라 재시작하면 0부터. 질문 본문은 없고 의도별 건수만 센다.
 * 오래 보려면 앱 로그의 "증적 챗봇 질문" 줄(의도·결과 건수)을 모은다.
 */
@Component
public class DocQaStats {

    private final Map<String, LongAdder> byIntent = new ConcurrentHashMap<>();
    private final LongAdder unrecognized = new LongAdder();
    private final OffsetDateTime since;

    public DocQaStats(Clock clock) {
        this.since = OffsetDateTime.now(clock);
    }

    /** @param fellBack 규칙으로 해석하지 못해 본문 검색으로 넘겼다 */
    public void record(String intent, boolean fellBack) {
        byIntent.computeIfAbsent(intent, k -> new LongAdder()).increment();
        if (fellBack) unrecognized.increment();
    }

    public QuestionStats snapshot() {
        Map<String, Long> m = new TreeMap<>();
        byIntent.forEach((k, v) -> m.put(k, v.sum()));
        return new QuestionStats(since, m.values().stream().mapToLong(Long::longValue).sum(), unrecognized.sum(), m);
    }
}
