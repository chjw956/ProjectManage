package com.example.projtrack.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/** 전역 역할 지정 (SYS_ADMIN). roles: SYS_ADMIN, PMO, FINANCE 중 0개 이상, 사유 필수 */
public record SetRolesRequest(@NotNull List<String> roles, @NotBlank String reason) {}
