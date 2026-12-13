package com.example.projtrack.briefing.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/** 온보딩 브리핑 (slice-integration.md §C). 예산 금액은 넣지 않는다 */
public final class BriefingDtos {

    private BriefingDtos() {}

    /** 브리핑 본문. 고정본은 이 형태 그대로 JSON으로 저장한다 */
    @Schema(name = "Briefing")
    public record Briefing(
        LocalDate generatedOn,
        Overview overview,
        Status status,
        List<Event> events, long majorEventTotal,
        List<Decision> decisions, int validDecisionTotal,
        Open open,
        List<Doc> documents, List<Folder> folders,
        List<Person> people) {}

    @Schema(name = "BriefingOverview")
    public record Overview(Long projectId, String name, String type, String phase, LocalDate startDate,
                           LocalDate endDate, String summary, String ownerDeptName, String securityLevel,
                           GrantInfo grant) {}

    @Schema(name = "BriefingGrantInfo")
    public record GrantInfo(String taskNo, String agency, LocalDate agreementStart, LocalDate agreementEnd) {}

    @Schema(name = "BriefingStatus")
    public record Status(String status, List<String> reasons, int progress, NextMilestone nextMilestone,
                         NextObligation nextObligation) {}

    @Schema(name = "BriefingNextMilestone")
    public record NextMilestone(String name, LocalDate plannedDate, long dDay) {}

    @Schema(name = "BriefingNextObligation")
    public record NextObligation(Long obligationId, String title, LocalDate deadline, long dDay) {}

    @Schema(name = "BriefingEvent")
    public record Event(long eventId, LocalDate date, String type, String summary) {}

    @Schema(name = "BriefingDecision")
    public record Decision(long decisionId, LocalDate date, String content, String background, String reason,
                           String decider) {}

    /** 미결 사항. evidenceMissing은 정부사업만 (그 외 null) */
    @Schema(name = "BriefingOpen")
    public record Open(List<Issue> issues, int openIssueTotal, int overdueObligations, int delayedTasks,
                       Integer evidenceMissing) {}

    @Schema(name = "BriefingIssue")
    public record Issue(long issueId, String title, String grade, LocalDate targetDate, String assignee,
                        boolean overdue) {}

    @Schema(name = "BriefingDoc")
    public record Doc(long documentId, String title, String source, String location, int refCount) {}

    @Schema(name = "BriefingFolder")
    public record Folder(Long folderId, String label, String path) {}

    @Schema(name = "BriefingPerson")
    public record Person(long userId, String name, String dept, String role, int recentActivity) {}

    /** 고정본 정보 */
    @Schema(name = "BriefingPin")
    public record Pin(Long briefingId, OffsetDateTime pinnedAt, String pinnedByName, String note) {}

    /**
     * 화면 응답.
     * @param showing        PINNED(고정본) / LIVE(지금 자동본)
     * @param changesSincePin 고정 뒤 쌓인 중요도 1 이상 타임라인 기록 수 (고정본이 없으면 0)
     */
    @Schema(name = "BriefingView")
    public record View(Briefing briefing, String showing, Pin pinned, long changesSincePin, boolean canPin,
                       List<Pin> history) {}

    @Schema(name = "BriefingPinRequest")
    public record PinRequest(String note) {}
}
