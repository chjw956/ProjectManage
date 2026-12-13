package com.example.projtrack.project.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 사업 홈 요약 응답 DTO (설계서 4.2).
 */
public record ProjectHomeResponse(
    Long projectId,
    String name,
    String type,
    String phase,
    String securityLevel,               // NORMAL, CONFIDENTIAL, SECRET
    String ownerDeptCode,
    String ownerDeptName,
    LocalDate startDate,
    LocalDate endDate,
    String summary,
    int progress,
    long openIssueCount,
    StatusSignalInfo statusSignal,
    NextMilestoneInfo nextMilestone,     // null 가능
    List<RecentEventInfo> recentEvents,
    ArchiveInfo archive,                 // 보관(종료)된 사업이면 일시·보관한 사람·사유, 아니면 null
    boolean canManage,                   // 사업 정보 수정·보관 (활성 PM, PMO(기밀 제외)). 보관 사업은 false
    boolean canUnarchive                 // 보관 해제 (PMO)
) {
    public record ArchiveInfo(java.time.OffsetDateTime archivedAt, String archivedByName, String reason) {}

    public record StatusSignalInfo(String status, List<String> reasons) {}

    public record NextMilestoneInfo(String name, LocalDate plannedDate, long dDay) {}

    public record RecentEventInfo(
        Long eventId,
        LocalDate eventDate,
        String type,
        String summary
    ) {}
}
