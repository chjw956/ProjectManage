package com.example.projtrack.wbs.dto;

/**
 * Task 기본 정보 수정 요청 (이름·부서·담당자).
 * 담당자: assigneeUserId(사업 활성 참여자)를 우선 쓰고, 외부 인력은 assignee 문자열로 지정한다.
 * 첫 배정(미지정 → 담당자)은 사유 없음, 담당 변경·해제는 reason 필수 (결정 D-5, history-logging 스킬).
 */
public record UpdateTaskRequest(
    String name,
    String dept,
    String assignee,
    Long assigneeUserId,
    String priority,        // HIGH, MID, LOW, 빈 문자열이면 해제 (업무 카드)
    String reason
) {}
