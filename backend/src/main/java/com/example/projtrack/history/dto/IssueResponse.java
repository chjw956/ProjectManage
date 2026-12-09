package com.example.projtrack.history.dto;

import java.time.LocalDate;

/**
 * 이슈 응답.
 * overdue는 저장하지 않고 조회 시 Clock 기준으로 계산한다 (해결 전이고 목표일 &lt; 오늘).
 *
 * @param status     OPEN, IN_PROGRESS, CLOSED
 * @param resolution 해결 내용 (해결 시 필수)
 */
public record IssueResponse(
    Long issueId,
    String title,
    String grade,
    String status,
    String assignee,
    LocalDate occurredAt,
    LocalDate targetDate,
    String response,
    boolean overdue,
    Long assigneeUserId,
    String resolution,
    LocalDate resolvedAt
) {
    public IssueResponse(Long issueId, String title, String grade, String status, String assignee,
                         LocalDate occurredAt, LocalDate targetDate, String response, boolean overdue) {
        this(issueId, title, grade, status, assignee, occurredAt, targetDate, response, overdue, null, null, null);
    }
}
