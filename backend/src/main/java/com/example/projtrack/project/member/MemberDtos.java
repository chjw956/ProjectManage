package com.example.projtrack.project.member;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import com.example.projtrack.auth.dto.AffiliationResponse;

import java.time.LocalDate;
import java.util.List;

/** 참여자 관리 API 요청·응답 */
public final class MemberDtos {

    private MemberDtos() {}

    /** role: PM, MEMBER, APPROVER, EXTERNAL. active = 오늘 기준 활성 참여. affiliations = 재직 중인 소속(겸직이면 2개) */
    public record MemberResponse(
        Long memberId,
        Long userId,
        String username,
        String displayName,
        String deptName,
        String employmentStatus,
        String role,
        LocalDate joinedAt,
        LocalDate leftAt,
        boolean active,
        List<AffiliationResponse> affiliations
    ) {}

    /** 참여자 추가. joinedAt 미지정이면 오늘, reason은 선택 (S1-3) */
    public record AddMemberRequest(
        @NotNull Long userId,
        @NotBlank @Pattern(regexp = "PM|MEMBER|APPROVER|EXTERNAL") String role,
        LocalDate joinedAt,
        String reason
    ) {}

    /** 역할 변경·이탈일 지정. reason 필수 */
    public record UpdateMemberRequest(
        @Pattern(regexp = "PM|MEMBER|APPROVER|EXTERNAL") String role,
        LocalDate leftAt,
        @NotBlank String reason
    ) {}

    /** 사용자 검색 결과 (최소 항목만) */
    public record UserSummary(Long userId, String username, String displayName, String deptName, String rankName,
                              List<AffiliationResponse> affiliations) {}
}
