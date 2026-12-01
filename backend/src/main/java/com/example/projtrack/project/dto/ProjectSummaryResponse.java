package com.example.projtrack.project.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 포트폴리오 목록 카드용 응답 DTO (설계서 4.1).
 * 사업명, 유형, 단계, 상태 신호등, 진척률, 다음 마일스톤 D-day, 열린 이슈 수.
 *
 * <p>{@code masked = true}(기밀 사업의 비참여 팀장·관리자)이면 projectId·name·statusSignal.status만 채우고
 * 나머지는 null, reasons는 빈 배열이다.</p>
 */
public record ProjectSummaryResponse(
    Long projectId,
    String name,
    String type,                        // INTERNAL, GOV — masked면 null
    String phase,
    LocalDate startDate,
    LocalDate endDate,
    Integer progress,                   // masked면 null
    Long openIssueCount,                // masked면 null
    StatusSignalInfo statusSignal,
    NextMilestoneInfo nextMilestone,     // null 가능 — 다음 마일스톤 없을 때, masked
    boolean masked
) {
    public record StatusSignalInfo(String status, List<String> reasons) {}

    /** 다음 마일스톤 정보. dDay &lt; 0 이면 D-|dDay|, 0이면 D-Day, &gt; 0이면 초과 */
    public record NextMilestoneInfo(String name, LocalDate plannedDate, long dDay) {}
}
