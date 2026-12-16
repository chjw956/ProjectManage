package com.example.projtrack.evidence.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/** 증빙 체크리스트·유형 (slice-evidence.md §C~§F) */
public final class EvidenceDtos {

    private EvidenceDtos() {}

    // ---- 요청 ----

    /** 대상에 증빙 유형 1건 추가 (활성 PM) */
    @Schema(name = "EvidenceAddRequest")
    public record AddRequest(
        @NotNull @Pattern(regexp = "PAYMENT|OBLIGATION") String targetType,
        @NotNull Long targetId,
        @NotNull Long evidenceTypeId
    ) {}

    /** 기본 증빙 넣기. 대상을 비우면 사업의 모든 집행 항목·의무 일정 */
    @Schema(name = "EvidenceDefaultsRequest")
    public record DefaultsRequest(
        @Pattern(regexp = "PAYMENT|OBLIGATION") String targetType,
        Long targetId
    ) {}

    @Schema(name = "EvidenceStatusRequest")
    public record StatusRequest(
        @NotNull @Pattern(regexp = "MISSING|SUBMITTED|CONFIRMED|NOT_APPLICABLE") String status,
        @Size(max = 1000) String reason
    ) {}

    @Schema(name = "EvidenceTypeRequest")
    public record TypeRequest(
        @NotBlank @Size(max = 50) @Pattern(regexp = "[A-Z0-9_]+", message = "코드는 영문 대문자·숫자·_만 쓸 수 있습니다") String code,
        @NotBlank @Size(max = 100) String name,
        @Pattern(regexp = "PAYMENT|OBLIGATION") String defaultTarget,
        Integer sortOrder,
        Boolean active,
        /** 챗봇 동의어 (쉼표 구분, 합쳐 500자). null이면 유지, 빈 문자열이면 비운다 */
        @Size(max = 500) String aliases
    ) {
        /** 별칭 없이 (기존 호출용) */
        public TypeRequest(String code, String name, String defaultTarget, Integer sortOrder, Boolean active) {
            this(code, name, defaultTarget, sortOrder, active, null);
        }
    }

    // ---- 응답 ----

    /**
     * 증빙 1건.
     * {@code targetDate}: 집행 항목은 실집행일(없으면 계획일), 의무 일정은 기한.
     * {@code missing}: 서버 계산 (미제출 + 실집행 있음 / 완료·기한 초과 의무 일정)
     */
    @Schema(name = "EvidenceItemResponse")
    public record Item(
        Long evidenceItemId, String targetType, Long targetId, String targetName, LocalDate targetDate,
        Long budgetLineId, String budgetLineName,
        Long evidenceTypeId, String typeName, String status, boolean missing, String naReason,
        String confirmedByName, OffsetDateTime confirmedAt, int fileCount
    ) {}

    @Schema(name = "EvidenceSummary")
    public record Summary(int total, int missing, int submitted, int confirmed, int notApplicable, int obligationMissing) {}

    /** 비목별 누락 (집행 항목만). lineId null = 미연결 */
    @Schema(name = "EvidenceLineMissing")
    public record LineMissing(Long lineId, String lineName, int missing) {}

    /**
     * 증빙 탭·대상별 체크리스트 한 번에.
     * canEdit: 활성 PM(유형 추가·삭제·해당없음), canWrite: 제출, canConfirm: 확인완료(PM·PMO), canExport: 예산 금액 권한
     */
    @Schema(name = "EvidenceOverview")
    public record Overview(
        List<Item> items, Summary summary, List<LineMissing> byLine,
        boolean canEdit, boolean canWrite, boolean canConfirm, boolean canExport
    ) {}

    @Schema(name = "EvidenceTypeResponse")
    public record Type(Long evidenceTypeId, String code, String name, String defaultTarget, int sortOrder, boolean active,
                       List<String> aliases) {}

    @Schema(name = "EvidenceDefaultsResponse")
    public record DefaultsResult(int added) {}
}
