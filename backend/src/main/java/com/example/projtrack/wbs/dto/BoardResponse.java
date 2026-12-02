package com.example.projtrack.wbs.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 칸반 보드 (GET /api/v1/projects/{projectId}/board).
 * 카드 = 세부 Task + 하위 Task가 없는 공정. 지연·D-day는 서버에서 계산한다.
 *
 * @param doneHidden 완료 열에서 숨긴 카드 수 (최근 14일보다 오래 전에 완료, includeAllDone=false일 때)
 */
public record BoardResponse(List<Card> cards, int doneHidden) {

    /**
     * @param status   PENDING, IN_PROGRESS, REVIEW, DONE
     * @param dDay     공통 규칙: 음수 = 남은 일수, 양수 = 지난 일수, 마감 미정이면 null
     */
    public record Card(
        Long taskId, Long processId, String processName, String name,
        String status, String priority, int progress,
        Long assigneeUserId, String assignee,
        LocalDate plannedStart, LocalDate plannedEnd, LocalDate actualEnd,
        Long dDay, boolean delayed,
        long commentCount, long attachmentCount
    ) {}
}
