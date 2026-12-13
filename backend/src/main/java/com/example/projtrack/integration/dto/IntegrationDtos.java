package com.example.projtrack.integration.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

/**
 * 연동 API 응답·요청 (slice-integration.md §B·§D). 모든 응답에 화면 링크(url)를 넣어 LLM 답변의 근거로 쓰게 한다.
 * 예산 금액은 넣지 않는다 (결정 I-5).
 */
public final class IntegrationDtos {

    private IntegrationDtos() {}

    @Schema(name = "IntegrationNextMilestone")
    public record NextMilestone(String name, LocalDate plannedDate, long dDay) {}

    @Schema(name = "IntegrationNextObligation")
    public record NextObligation(String title, LocalDate deadline, long dDay) {}

    @Schema(name = "IntegrationProjectRow")
    public record ProjectRow(Long projectId, String name, String type, String phase, LocalDate startDate,
                             LocalDate endDate, String status, List<String> reasons, Integer progress,
                             Long openIssueCount, NextMilestone nextMilestone, NextObligation nextObligation,
                             Integer evidenceMissing, String url) {}

    @Schema(name = "IntegrationPerson")
    public record Person(Long userId, String name, String dept, String role) {}

    @Schema(name = "IntegrationRecentEvent")
    public record RecentEvent(Long eventId, LocalDate date, String type, String summary) {}

    @Schema(name = "IntegrationProjectDetail")
    public record ProjectDetail(ProjectRow project, String summary, String ownerDeptName,
                                List<Person> people, List<RecentEvent> recentEvents) {}

    /** 사업 하위 자료 + 그 화면 링크 */
    public record Linked<T>(String url, T data) {}

    /** 집행률·지연 건수만 (금액 없음, I-5). executionRate는 계획 총액이 0이면 null */
    @Schema(name = "IntegrationBudgetRate")
    public record BudgetRate(Double executionRate, int delayed, int totalCount, String url) {}

    /**
     * 회의록 이벤트.
     * @param externalId 회의록 시스템의 ID (재전송 안전, 100자 이내)
     * @param date       회의 일자 (미래 불가, 없으면 오늘)
     */
    @Schema(name = "IntegrationMeetingRequest")
    public record MeetingRequest(String externalId, LocalDate date, String title, String summary, String url) {}

    /** 그룹웨어 결재 완료. paymentId가 있으면 그 집행 항목의 결재 문서 번호·링크가 비어 있을 때 채운다 */
    @Schema(name = "IntegrationApprovalRequest")
    public record ApprovalRequest(String externalId, LocalDate date, String docNo, String title, String url,
                                  Long paymentId) {}

    /** @param created false면 같은 외부 ID로 이미 받은 기록 */
    @Schema(name = "IntegrationRecorded")
    public record Recorded(Long eventId, boolean created, String url) {}
}
