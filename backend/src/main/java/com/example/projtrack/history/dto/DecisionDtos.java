package com.example.projtrack.history.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/** 결정 로그 요청·응답 (slice-collab-work §E) */
public final class DecisionDtos {

    private DecisionDtos() {}

    /**
     * 결정 등록. replacesDecisionId를 주면 그 결정(유효)을 "변경됨"으로 바꾸고 이 결정을 후속으로 잇는다.
     * decisionDate 미지정이면 오늘, deciderUserId 미지정이면 등록자(PM).
     */
    @Schema(name = "DecisionCreateRequest")
    public record Create(
        LocalDate decisionDate,
        @NotBlank String content,
        String background,
        String alternatives,
        @NotBlank String reason,
        Long deciderUserId,
        String impact,
        Long replacesDecisionId
    ) {}

    @Schema(name = "DecisionDiscardRequest")
    public record Discard(@NotBlank @Size(max = 1000) String reason) {}

    /** 이전·후속 결정 요약 (링크용) */
    @Schema(name = "DecisionRef")
    public record DecisionRef(Long decisionId, LocalDate decisionDate, String content, String status) {}

    /**
     * @param status VALID(유효), CHANGED(변경됨), DISCARDED(폐기)
     */
    @Schema(name = "DecisionResponse")
    public record Response(
        Long decisionId,
        LocalDate decisionDate,
        String content,
        String background,
        String alternatives,
        String reason,
        String decider,
        Long deciderUserId,
        String impact,
        String status,
        String discardedReason,
        DecisionRef predecessor,
        DecisionRef successor,
        Long eventId
    ) {}
}
