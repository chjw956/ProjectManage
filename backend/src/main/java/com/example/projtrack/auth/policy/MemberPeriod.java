package com.example.projtrack.auth.policy;

import java.time.LocalDate;

/** project_member 한 행의 역할과 이탈일. leftAt이 null이거나 오늘 이후면 활성. */
public record MemberPeriod(String role, LocalDate leftAt) {}
