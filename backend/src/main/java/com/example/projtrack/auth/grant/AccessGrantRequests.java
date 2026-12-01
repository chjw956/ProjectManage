package com.example.projtrack.auth.grant;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** 기밀 열람 권한 API 요청 본문 */
public final class AccessGrantRequests {

    private AccessGrantRequests() {}

    /** PMO의 열람 요청. days: 1~30일 */
    public record Create(@NotBlank String reason, @NotNull @Min(1) @Max(30) Integer days) {}

    /** PM의 승인·거절 */
    public record Decide(@NotBlank @Pattern(regexp = "APPROVE|REJECT") String decision, String comment) {}

    /** PM의 회수 (사유 필수) */
    public record Revoke(@NotBlank String reason) {}
}
