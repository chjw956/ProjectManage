package com.example.projtrack.docqa;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * 증적 챗봇 설정 (slice-evidence-qa.md §H). 기본은 꺼져 있다({@code enabled=false}): 새벽 배치·대기열 작업자·
 * 변경 계기(첨부·저장·폴더)가 모두 멈춘다. 기밀 전환 시 색인 삭제는 꺼져 있어도 한다.
 *
 * @param enabled        색인·챗봇 사용
 * @param async          계기 처리를 별도 스레드에서 (테스트는 false)
 * @param index          색인 파이프라인
 * @param stopwords      질문 꼬리말 (Q-a2·Q-b)
 * @param amountKeywords 파일명에 있으면 금액 민감 (Q-5 3)
 * @param rateLimit      사용자당 분당 질문 수 (Q-a2)
 * @param synonyms       일반 동의어 {@code "기한=마감,데드라인"} (오른쪽을 왼쪽으로 바꾼다, Q-12·U-4)
 * @param intents        의도 단서 단어 덮어쓰기 {@code docqa.intents.EVIDENCE_MISSING: [누락, …]}. 비우면 코드 기본값
 *                       ({@code QuestionInterpreter.DEFAULT_KEYWORDS})
 */
@ConfigurationProperties(prefix = "docqa")
public record DocQaProperties(
    boolean enabled,
    boolean async,
    Index index,
    List<String> stopwords,
    List<String> amountKeywords,
    int rateLimit,
    List<String> synonyms,
    Map<String, List<String>> intents
) {

    /**
     * @param cron              새벽 전체 훑기 (기본 04:00, DB 백업 뒤)
     * @param pollDelay         대기열 확인 간격 (R-3)
     * @param workers           동시에 추출하는 파일 수
     * @param maxFileMb         이보다 큰 파일은 SKIPPED(TOO_LARGE)
     * @param maxDepth          폴더 아래 탐색 깊이 (R-2)
     * @param maxFilesPerProject 사업당 파일 수 상한. 넘는 파일은 SKIPPED(FILE_LIMIT) (R-2)
     * @param timeout           파일당 추출 시간
     * @param maxChars          파일당 본문 글자 수 상한
     * @param claimTimeout      작업자가 집고 이 시간이 지나도 끝나지 않으면 다시 집는다
     */
    public record Index(
        String cron,
        Duration pollDelay,
        int workers,
        int maxFileMb,
        int maxDepth,
        int maxFilesPerProject,
        Duration timeout,
        int maxChars,
        Duration claimTimeout
    ) {}

    public long maxFileBytes() {
        return (long) index.maxFileMb() * 1024 * 1024;
    }
}
