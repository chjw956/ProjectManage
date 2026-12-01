package com.example.projtrack.mywork;

import java.time.LocalDate;
import java.util.List;

/**
 * 내 업무 (GET /api/v1/me/work). 모든 값은 서버에서 계산한다.
 *
 * @param assigned 나에게 배정된 미완료 세부 Task (지연 → 마감 빠른 순)
 * @param dueSoon  그중 지연이거나 7일 이내 마감
 * @param pmRisks  내가 활성 PM인 사업 중 상태가 주의·위험인 사업
 */
public record MyWorkResponse(List<WorkItem> assigned, List<WorkItem> dueSoon, List<PmRisk> pmRisks) {

    /** dDay: 프로젝트 공통 규칙 (음수 = 남은 일수, 0 = 당일, 양수 = 지난 일수), 마감 미정이면 null */
    public record WorkItem(Long taskId, Long projectId, String projectName, String processName, String name,
                           String status, int progress, LocalDate dueDate, Long dDay, boolean delayed) {}

    /** status: CAUTION, DANGER */
    public record PmRisk(Long projectId, String projectName, String status, List<String> reasons) {}
}
