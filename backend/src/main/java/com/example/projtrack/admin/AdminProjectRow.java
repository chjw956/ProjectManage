package com.example.projtrack.admin;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 관리자 콘솔 전체 사업 표 한 행 (slice-admin.md §B). 금액은 없다(집행률만).
 * {@code masked}면 기밀 사업의 이름·상태 신호만 의미가 있다.
 */
public record AdminProjectRow(
    Long projectId,
    String name,
    String type,                    // masked면 null
    String securityLevel,           // masked면 null
    String ownerDeptName,           // masked면 null
    List<PmRef> pms,                // 활성 PM. 비어 있으면 "PM 없음" 경고. masked면 빈 목록
    String status,                  // 상태 신호 NORMAL·CAUTION·DANGER
    List<String> reasons,           // masked면 빈 목록
    Integer progress,
    Long nextObligationDDay,        // 정부사업 가장 가까운 미완료 의무 일정 D-day (양수 = 초과)
    Integer evidenceMissing,
    BigDecimal executionRate,       // 집행 총액 ÷ 계획 총액 % (계획 없음이면 null)
    LocalDate lastEventDate,        // 최근 기록일
    boolean archived,
    java.time.OffsetDateTime archivedAt,
    boolean masked,
    boolean canManage               // PM 지정·정보 수정·보관 버튼 (기밀·보관 사업은 false)
) {
    public record PmRef(Long userId, String displayName) {}
}
