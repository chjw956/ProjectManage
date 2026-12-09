package com.example.projtrack.history.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

/** 타임라인 전체 화면 (slice-collab-work §F) */
public final class TimelineDtos {

    private TimelineDtos() {}

    /** 근거 문서: 이벤트에 직접 연결된 문서 + 대상(결정·이슈)에 첨부된 문서 */
    @Schema(name = "TimelineDoc")
    public record Doc(Long documentId, String title, String source, String location) {}

    /**
     * @param importance  0 잦은 진행, 1 일반 변경, 2 주요 사건
     * @param beforeState 변경 전 (JSON 문자열, 없으면 null)
     * @param afterState  변경 후 (JSON 문자열, 없으면 null)
     * @param refType     관련 대상 (TASK, MILESTONE, ISSUE, DECISION, MEMBER …)
     */
    @Schema(name = "TimelineItem")
    public record Item(
        Long eventId,
        LocalDate eventDate,
        String type,
        String summary,
        String author,
        String source,
        int importance,
        String reason,
        String beforeState,
        String afterState,
        String refType,
        Long refEntityId,
        List<Doc> documents
    ) {}

    /** 쪽 단위 결과. total = 조건에 맞는 전체 건수 */
    @Schema(name = "TimelinePage")
    public record Page(List<Item> items, long total, int page, int size) {}
}
