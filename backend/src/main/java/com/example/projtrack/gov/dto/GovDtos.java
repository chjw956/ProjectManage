package com.example.projtrack.gov.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** 정부사업 협약·비목 (slice-budget.md §D·§E). 요청 금액은 원, 응답 금액은 BudgetAmountMasker를 거친다 */
public final class GovDtos {

    private GovDtos() {}

    // ---- 요청 ----

    /** 협약 저장. 기존 협약의 기간·금액이 바뀌면 {@code reason} 필수 (승인일은 사유에 적는다) */
    @Schema(name = "GrantRequest")
    public record GrantRequest(
        @Size(max = 100) String taskNo,
        @Size(max = 300) String agency,
        LocalDate agreementStart,
        LocalDate agreementEnd,
        @PositiveOrZero BigDecimal govAmount,
        @PositiveOrZero BigDecimal companyAmount,
        @Size(max = 1000) String reason
    ) {}

    /** 비목 등록·수정. 수정에서 예산이 바뀌면 {@code reason} 필수 */
    @Schema(name = "BudgetLineRequest")
    public record LineRequest(
        @NotBlank @Size(max = 200) String name,
        @NotNull @PositiveOrZero BigDecimal budget,
        @Size(max = 1000) String reason
    ) {}

    // ---- 응답 ----

    @Schema(name = "GrantResponse")
    public record Grant(
        Long grantId, String taskNo, String agency, LocalDate agreementStart, LocalDate agreementEnd,
        BigDecimal govAmount, BigDecimal govMillion, BigDecimal companyAmount, BigDecimal companyMillion,
        BigDecimal totalMillion
    ) {}

    /** 비목 행. 집행액·잔액·집행률은 연결된 집행 항목에서 계산 */
    @Schema(name = "BudgetLineResponse")
    public record Line(
        Long lineId, String name, BigDecimal budget, BigDecimal budgetMillion, BigDecimal executedMillion,
        BigDecimal remainingMillion, BigDecimal executionRate, int paidCount,
        int evidenceMissing,  // 이 비목에 연결된 집행 항목의 증빙 누락 수 (4b, 계산)
        BigDecimal pendingMillion,            // 법인카드 집행 예정액 (매칭된 결재 전 거래, slice-wa.md §E)
        BigDecimal expectedRemainingMillion   // 예상 잔액 = 예산 − 집행 − 예정 (음수 허용)
    ) {}

    /**
     * 정부사업 섹션 한 번에.
     * {@code mismatch}: 비목 예산 합계 ≠ 정부출연금 + 기업부담금 (금액 권한이 없으면 null)
     */
    @Schema(name = "GrantOverview")
    public record Overview(
        Grant grant, List<Line> lines,
        BigDecimal budgetMillion, BigDecimal executedMillion, BigDecimal remainingMillion, BigDecimal executionRate,
        BigDecimal pendingMillion, BigDecimal expectedRemainingMillion,
        int unlinkedCount, int excludedCount, Boolean mismatch,
        boolean canEditGrant, boolean canEditLines, boolean amountVisible
    ) {}
}
