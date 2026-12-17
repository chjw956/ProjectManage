package com.example.projtrack.budget.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 예산 집행 현황 요청·응답 (slice-budget.md §B·§C).
 * 금액 요청은 원 단위(B-8). 응답 금액은 금액 조회 권한이 없으면 null이고 {@code amountMasked = true}.
 */
public final class BudgetDtos {

    private BudgetDtos() {}

    // -------------------------------------------------------------------------
    // 요청
    // -------------------------------------------------------------------------

    /**
     * 집행 항목 등록·수정. 수정은 보낸 값으로 모두 바꾼다(비운 값은 비운다).
     * 계획일·계획금액 변경, 실집행 수정·취소면 {@code reason} 필수.
     */
    @Schema(name = "PaymentRequest")
    public record PaymentRequest(
        @NotBlank @Size(max = 300) String name,
        @NotNull @Pattern(regexp = "ADVANCE|INTERIM|FINAL|OTHER") String payType,
        @Pattern(regexp = "OWN|PARTNER|JOINT|JV") String executorType,
        @NotNull LocalDate plannedDate,
        @PositiveOrZero BigDecimal plannedAmount,
        LocalDate actualDate,
        @PositiveOrZero BigDecimal actualAmount,
        boolean checkFlag,
        @Size(max = 100) String approvalDocNo,
        @Size(max = 2000) String approvalDocUrl,
        String memo,
        @Size(max = 1000) String reason,
        /** 비목 (정부사업만, 그 사업 협약의 비목). 연결·변경은 이력 없음 */
        Long budgetLineId
    ) {}

    @Schema(name = "PaymentDeleteRequest")
    public record DeleteRequest(@NotBlank @Size(max = 1000) String reason) {}

    /** 기준 이벤트 저장. 예정일이 바뀌면(미정 포함) {@code reason} 필수 */
    @Schema(name = "BaseEventRequest")
    public record BaseEventRequest(
        @NotBlank @Size(max = 300) String name,
        LocalDate plannedDate,
        String memo,
        @Size(max = 1000) String reason
    ) {}

    // -------------------------------------------------------------------------
    // 응답
    // -------------------------------------------------------------------------

    @Schema(name = "BaseEventResponse")
    public record BaseEvent(Long baseEventId, String name, LocalDate plannedDate, String memo) {}

    /**
     * 집행 항목 한 건.
     *
     * @param plannedAmount / actualAmount 원 단위 (수정 폼용). 금액 권한이 없으면 null
     * @param plannedMillion / actualMillion 백만원 반올림 (표시용). 금액 권한이 없으면 null
     * @param status   PLANNED 예정, PAID 집행, DELAYED 지연 (계산)
     * @param timing   BEFORE 설립 전·선투자, AFTER 설립 후, UNCLASSIFIED 미분류 (계산)
     * @param incomplete 계획금액 미정·주체 미지정·입력 확인 중 하나라 합계에서 빠짐
     */
    @Schema(name = "PaymentResponse")
    public record Payment(
        Long paymentId, String name, String payType, String executorType,
        LocalDate plannedDate, BigDecimal plannedAmount, BigDecimal plannedMillion,
        LocalDate actualDate, BigDecimal actualAmount, BigDecimal actualMillion,
        String status, String timing, boolean checkFlag, boolean incomplete,
        String approvalDocNo, String approvalDocUrl, String source, String memo,
        boolean amountMasked, Long budgetLineId
    ) {}

    /** 조회 조건에 해당하는 항목의 합계 (백만원). 집행률은 마스킹과 무관하게 나간다 */
    @Schema(name = "BudgetSummary")
    public record Summary(BigDecimal plannedMillion, BigDecimal executedMillion, BigDecimal executionRate,
                          int delayed, boolean amountMasked) {}

    /** 입력 점검 배너 (종류별 건수, 한 항목이 여러 종류에 잡힐 수 있다) */
    @Schema(name = "BudgetInputCheck")
    public record InputCheck(int needsCheck, int plannedAmountMissing, int executorMissing, int incompleteCount) {}

    /**
     * 월별 소계·누계 한 행 (백만원). month = "2026-11"
     */
    @Schema(name = "BudgetMonthRow")
    public record MonthRow(String month, BigDecimal plannedMillion, BigDecimal executedMillion,
                           BigDecimal cumPlannedMillion, BigDecimal cumExecutedMillion, BigDecimal remainingMillion,
                           BigDecimal cumRate, boolean baseEventMonth) {}

    /**
     * 예산 집행 현황 한 화면.
     *
     * @param totalCount 필터 전 전체 건수 ("n / 전체건")
     * @param canEdit    활성 PM이라 기준 이벤트·집행 항목을 고칠 수 있는지
     */
    @Schema(name = "BudgetOverview")
    public record Overview(BaseEvent baseEvent, int totalCount, List<Payment> items, Summary summary,
                           InputCheck inputCheck, List<MonthRow> monthly, boolean canEdit, boolean amountVisible,
                           Balance balance) {}

    /**
     * 사업 전체 잔액 (필터와 무관, 백만원, slice-wa.md §E·결정 C-10). 금액 권한이 없으면 금액은 null, 건수만.
     *
     * @param remainingMillion         계획 총액 − 집행 총액 (입력 불완전 항목 제외)
     * @param pendingMillion           법인카드 집행 예정액 (매칭된 결재 전 거래)
     * @param pendingCount             예정 거래 수
     * @param expectedRemainingMillion 잔액 − 예정액
     */
    @Schema(name = "BudgetBalance")
    public record Balance(BigDecimal remainingMillion, BigDecimal pendingMillion, int pendingCount,
                          BigDecimal expectedRemainingMillion) {}
}
